package dev.jesusmarentes.accountpulse.ingest;

import dev.jesusmarentes.accountpulse.config.AppProperties;
import dev.jesusmarentes.accountpulse.config.RateLimiter;
import dev.jesusmarentes.accountpulse.event.Event;
import dev.jesusmarentes.accountpulse.event.EventMessage;
import dev.jesusmarentes.accountpulse.event.EventParser;
import dev.jesusmarentes.accountpulse.event.InvalidEventException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Receives Events. The allowed origins depend on the key, so they are checked here; see also {@link PreflightFilter}.
 */
@RestController
@Profile("api")
public class EventsController {

	static final int MAX_BATCH = 500;
	static final int MAX_BYTES = 1024 * 1024;
	private static final Logger log = LoggerFactory.getLogger(EventsController.class);

	private final ApiKeys keys;
	private final RateLimiter limiter;
	private final EventPublisher publisher;
	private final AppProperties properties;
	private final Clock clock;
	private final Counter accepted;
	private final Counter rejections;

	EventsController(ApiKeys keys, RateLimiter limiter, EventPublisher publisher, AppProperties properties,
			Clock clock, MeterRegistry metrics) {
		this.keys = keys;
		this.limiter = limiter;
		this.publisher = publisher;
		this.properties = properties;
		this.clock = clock;
		this.accepted = metrics.counter("accountpulse.events.accepted");
		this.rejections = metrics.counter("accountpulse.events.rejected");
	}

	record Rejection(int index, String event_id, String code, String message) {
	}

	record Result(int accepted, List<Rejection> rejected) {
	}

	@PostMapping("/v1/events")
	ResponseEntity<?> receive(HttpServletRequest request,
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
			@RequestHeader(value = HttpHeaders.ORIGIN, required = false) String origin) throws IOException {
		Optional<ApiKey> found;
		try {
			found = authorization != null && authorization.startsWith("Bearer ")
					? keys.find(authorization.substring("Bearer ".length()).trim())
					: Optional.empty();
		}
		catch (DataAccessException e) {
			log.warn("Could not check an API key: {}", e.toString());
			return unavailable(origin);
		}
		if (found.isEmpty()) {
			return error(HttpStatus.UNAUTHORIZED, origin, "invalid_key", "The API key is missing, wrong or revoked");
		}
		ApiKey key = found.get();
		// Requests with no Origin do not come from a page. They are accepted because any other client could forge it.
		if (origin != null && key.isImport()) {
			return error(HttpStatus.FORBIDDEN, origin, "server_only_key", "Import keys cannot be used from a browser");
		}
		if (origin != null && !key.allowedOrigins().contains(origin)) {
			return error(HttpStatus.FORBIDDEN, origin, "origin_not_allowed", "This origin is not allowed for the key");
		}

		Duration wait = limiter.check(key.id().toString(),
				key.isImport() ? properties.importLimit() : properties.ingestionLimit());
		if (!wait.isZero()) {
			// Rounded up, or the client would come back too early.
			return cors(ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).header(HttpHeaders.RETRY_AFTER,
					String.valueOf(wait.plusMillis(999).toSeconds())), origin)
					.body(Map.of("code", "too_many_requests", "message", "Wait before retrying the same batch"));
		}

		byte[] body = request.getInputStream().readNBytes(MAX_BYTES + 1);
		if (body.length > MAX_BYTES) {
			return error(HttpStatus.CONTENT_TOO_LARGE, origin, "body_too_large", "The body cannot exceed 1 MiB");
		}
		JsonNode events;
		try {
			events = JsonMapper.shared().readTree(body).path("events");
		}
		catch (JacksonException e) {
			return error(HttpStatus.BAD_REQUEST, origin, "malformed_json", "The body is not valid JSON");
		}
		if (!events.isArray() || events.isEmpty() || events.size() > MAX_BATCH) {
			return error(HttpStatus.BAD_REQUEST, origin, "invalid_batch",
					"events must be an array of 1 to " + MAX_BATCH + " events");
		}

		Instant now = clock.instant();
		List<EventMessage> valid = new ArrayList<>();
		List<Rejection> rejected = new ArrayList<>();
		for (int i = 0; i < events.size(); i++) {
			try {
				Event event = EventParser.parse(events.get(i));
				EventParser.checkWindow(event, key.isImport(), now);
				valid.add(new EventMessage(key.workspaceId(), event));
			}
			catch (InvalidEventException e) {
				rejections.increment();
				rejected.add(new Rejection(i, events.get(i).path("event_id").asString(null), e.code(), e.getMessage()));
			}
		}
		if (!valid.isEmpty()) {
			try {
				publisher.publish(valid);
				accepted.increment(valid.size());
			}
			catch (EventPublisher.NotAcknowledgedException e) {
				log.warn("Kafka did not acknowledge a batch of {}: {}", valid.size(), e.getCause().toString());
				return unavailable(origin);
			}
		}
		return cors(ResponseEntity.status(valid.isEmpty() ? HttpStatus.BAD_REQUEST : HttpStatus.ACCEPTED), origin)
				.body(new Result(valid.size(), rejected));
	}

	private static ResponseEntity<?> unavailable(String origin) {
		return cors(ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, "5"), origin)
				.body(Map.of("code", "unavailable", "message", "The events were not stored. Retry the same batch"));
	}

	private static ResponseEntity<?> error(HttpStatus status, String origin, String code, String message) {
		return cors(ResponseEntity.status(status), origin).body(Map.of("code", code, "message", message));
	}

	private static ResponseEntity.BodyBuilder cors(ResponseEntity.BodyBuilder response, String origin) {
		if (origin != null) {
			response.header(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin)
					.header(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, HttpHeaders.RETRY_AFTER);
		}
		return response.header(HttpHeaders.VARY, HttpHeaders.ORIGIN);
	}
}
