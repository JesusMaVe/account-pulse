package dev.jesusmarentes.accountpulse.event;

import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Turns JSON into Events, enforcing the contract in docs/adr/0004-event-contract.md. */
public final class EventParser {

	private static final Set<String> FIELDS = Set.of("event_id", "name", "occurred_at", "user_id", "account_id",
			"properties");
	private static final Pattern UUID_FORMAT = Pattern
			.compile("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
	private static final Duration MAX_FUTURE = Duration.ofMinutes(5);
	private static final int MAX_PROPERTIES = 50;
	private static final int MAX_PROPERTIES_BYTES = 8 * 1024;

	private EventParser() {
	}

	public static Event parse(JsonNode node) {
		if (!node.isObject()) {
			throw new InvalidEventException("not_an_object", "An event must be a JSON object");
		}
		for (Map.Entry<String, JsonNode> field : node.properties()) {
			if (!FIELDS.contains(field.getKey())) {
				throw new InvalidEventException("unknown_field", "Only these fields are allowed: event_id, name, "
						+ "occurred_at, user_id, account_id, properties");
			}
		}
		return new Event(eventId(node), text(node, "name", 100), occurredAt(node), id(node, "user_id"),
				id(node, "account_id"), properties(node));
	}

	/** Checks the date window, which depends on the key that sent the Event. */
	public static void checkWindow(Event event, boolean isImport, Instant now) {
		if (event.occurredAt().isAfter(now.plus(MAX_FUTURE))) {
			throw new InvalidEventException("too_far_in_future", "occurred_at is more than 5 minutes in the future");
		}
		Instant oldest = isImport ? now.atOffset(ZoneOffset.UTC).minusMonths(12).toInstant()
				: now.minus(Duration.ofDays(7));
		if (event.occurredAt().isBefore(oldest)) {
			throw new InvalidEventException("too_old",
					"occurred_at is more than " + (isImport ? "12 months" : "7 days") + " old");
		}
	}

	private static UUID eventId(JsonNode node) {
		String value = required(node, "event_id");
		if (!UUID_FORMAT.matcher(value).matches()) {
			throw invalid("event_id", "must be a UUID");
		}
		return UUID.fromString(value);
	}

	private static Instant occurredAt(JsonNode node) {
		String value = required(node, "occurred_at");
		try {
			return OffsetDateTime.parse(value).toInstant().truncatedTo(ChronoUnit.MILLIS);
		}
		catch (DateTimeException e) {
			throw invalid("occurred_at", "must be an ISO 8601 date-time with an offset, such as 2027-01-31T10:00:00Z");
		}
	}

	private static String id(JsonNode node, String field) {
		String value = text(node, field, 128);
		if (value.contains("@")) {
			throw invalid(field, "must be an ID, not an email");
		}
		return value;
	}

	private static String text(JsonNode node, String field, int maxLength) {
		String value = required(node, field);
		if (value.isBlank() || !value.equals(value.strip()) || value.length() > maxLength
				|| value.chars().anyMatch(Character::isISOControl) || !isStorable(value)) {
			throw invalid(field, "must have 1 to " + maxLength
					+ " characters, with no spaces at the ends, control characters or incomplete ones");
		}
		return value;
	}

	private static String required(JsonNode node, String field) {
		JsonNode value = node.get(field);
		if (value == null || value.isNull()) {
			throw new InvalidEventException("missing_" + field, field + " is required");
		}
		if (!value.isString()) {
			throw invalid(field, "must be a string");
		}
		return value.stringValue();
	}

	private static JsonNode properties(JsonNode node) {
		JsonNode value = node.get("properties");
		if (value == null || value.isNull()) {
			return JsonMapper.shared().createObjectNode();
		}
		if (!value.isObject() || value.size() > MAX_PROPERTIES) {
			throw invalid("properties", "must be an object with at most " + MAX_PROPERTIES + " keys");
		}
		for (Map.Entry<String, JsonNode> entry : value.properties()) {
			String key = entry.getKey();
			JsonNode item = entry.getValue();
			if (key.isEmpty() || key.length() > 100 || item.isContainer()) {
				throw invalid("properties",
						"must have keys of 1 to 100 characters, and strings, numbers, booleans or null as values");
			}
			if (!isStorable(key) || item.isString() && !isStorable(item.stringValue())) {
				throw invalid("properties", "cannot contain the NUL character or half of a surrogate pair");
			}
			if (item.isFloatingPointNumber() && !Double.isFinite(item.doubleValue())) {
				throw invalid("properties", "cannot contain numbers beyond the range of a 64-bit float");
			}
		}
		if (value.toString().getBytes(StandardCharsets.UTF_8).length > MAX_PROPERTIES_BYTES) {
			throw invalid("properties", "cannot exceed 8 KiB");
		}
		return value;
	}

	/** PostgreSQL refuses NUL and unpaired surrogates. An accepted Event with one would never be stored. */
	private static boolean isStorable(String text) {
		return text.codePoints().noneMatch(c -> c == 0 || c >= Character.MIN_SURROGATE && c <= Character.MAX_SURROGATE);
	}

	private static InvalidEventException invalid(String field, String rule) {
		return new InvalidEventException("invalid_" + field, field + " " + rule);
	}
}
