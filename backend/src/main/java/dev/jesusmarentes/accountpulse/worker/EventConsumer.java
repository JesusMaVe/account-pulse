package dev.jesusmarentes.accountpulse.worker;

import dev.jesusmarentes.accountpulse.config.CommonConfig;
import dev.jesusmarentes.accountpulse.event.Event;
import dev.jesusmarentes.accountpulse.event.EventMessage;
import dev.jesusmarentes.accountpulse.event.InvalidEventException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Reads batches from Kafka and stores them, one transaction per Workspace. The offset is committed after this method
 * returns, so a crash repeats the batch and the unique constraint drops what was already stored.
 *
 * <p>Invalid messages go to the dead-letter topic. Any other failure is thrown, and {@link WorkerConfig} retries the
 * batch until it succeeds.
 */
@Component
@Profile("worker")
public class EventConsumer {

	private static final Logger log = LoggerFactory.getLogger(EventConsumer.class);

	private final EventStore store;
	private final KafkaTemplate<String, byte[]> kafka;
	// Registered from the start: Prometheus would miss the first event of a counter that appears with it.
	private final Counter stored;
	private final Counter duplicates;
	private final Counter deadLettered;
	private final Timer delay;

	EventConsumer(EventStore store, KafkaTemplate<String, byte[]> kafka, MeterRegistry metrics) {
		this.store = store;
		this.kafka = kafka;
		this.stored = metrics.counter("accountpulse.events.stored");
		this.duplicates = metrics.counter("accountpulse.events.duplicates");
		this.deadLettered = metrics.counter("accountpulse.events.dead.lettered");
		this.delay = Timer.builder("accountpulse.events.delay").description("From Kafka to PostgreSQL")
				.publishPercentileHistogram().maximumExpectedValue(Duration.ofMinutes(10)).register(metrics);
	}

	private record Parsed(ConsumerRecord<String, byte[]> source, Event event) {
	}

	@KafkaListener(topics = CommonConfig.RAW_TOPIC, concurrency = "${accountpulse.worker-concurrency}")
	void consume(List<ConsumerRecord<String, byte[]>> records) throws Exception {
		Map<UUID, List<Parsed>> byWorkspace = new LinkedHashMap<>();
		for (ConsumerRecord<String, byte[]> source : records) {
			try {
				EventMessage message = EventMessage.fromBytes(source.value());
				byWorkspace.computeIfAbsent(message.workspaceId(), id -> new ArrayList<>())
						.add(new Parsed(source, message.event()));
			}
			catch (InvalidEventException e) {
				deadLetter(source, e.code() + ": " + e.getMessage());
			}
		}
		for (Map.Entry<UUID, List<Parsed>> entry : byWorkspace.entrySet()) {
			store(entry.getKey(), entry.getValue());
		}
	}

	private void store(UUID workspaceId, List<Parsed> batch) throws Exception {
		try {
			int stored = store.store(workspaceId, batch.stream().map(Parsed::event).toList());
			this.stored.increment(stored);
			duplicates.increment(batch.size() - stored);
			long now = System.currentTimeMillis();
			for (Parsed parsed : batch) {
				delay.record(Math.max(0, now - parsed.source.timestamp()), TimeUnit.MILLISECONDS);
			}
		}
		catch (DataAccessException e) {
			if (!isInvalidData(e)) {
				throw e;
			}
			if (batch.size() == 1) {
				deadLetter(batch.get(0).source, "rejected_by_database: " + e.getMostSpecificCause().getMessage());
				return;
			}
			// PostgreSQL does not say which row it rejected, so store them one by one to find it.
			for (Parsed parsed : batch) {
				store(workspaceId, List.of(parsed));
			}
		}
	}

	/** SQLSTATE classes 22 (data exception) and 23 (constraint violation) fail the same way every time. */
	private static boolean isInvalidData(DataAccessException e) {
		return e.getMostSpecificCause() instanceof SQLException sql && sql.getSQLState() != null
				&& (sql.getSQLState().startsWith("22") || sql.getSQLState().startsWith("23"));
	}

	private void deadLetter(ConsumerRecord<String, byte[]> source, String reason) throws Exception {
		ProducerRecord<String, byte[]> message = new ProducerRecord<>(CommonConfig.DEAD_LETTER_TOPIC, source.key(),
				source.value());
		message.headers().add("reason", reason.getBytes(StandardCharsets.UTF_8));
		message.headers().add("original-partition", String.valueOf(source.partition()).getBytes(StandardCharsets.UTF_8));
		message.headers().add("original-offset", String.valueOf(source.offset()).getBytes(StandardCharsets.UTF_8));
		// Wait for the acknowledgement: if this fails, the offset must not advance.
		kafka.send(message).get(10, TimeUnit.SECONDS);
		deadLettered.increment();
		log.warn("Sent message {}-{} to the dead-letter topic: {}", source.partition(), source.offset(), reason);
	}
}
