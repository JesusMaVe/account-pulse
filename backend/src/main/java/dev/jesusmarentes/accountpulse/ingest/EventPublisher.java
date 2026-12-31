package dev.jesusmarentes.accountpulse.ingest;

import dev.jesusmarentes.accountpulse.config.AppProperties;
import dev.jesusmarentes.accountpulse.config.CommonConfig;
import dev.jesusmarentes.accountpulse.event.EventMessage;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
@Profile("api")
public class EventPublisher {

	private final KafkaTemplate<String, byte[]> kafka;
	private final AppProperties properties;

	EventPublisher(KafkaTemplate<String, byte[]> kafka, AppProperties properties) {
		this.kafka = kafka;
		this.properties = properties;
	}

	/**
	 * Returns only once Kafka has acknowledged every message. If it fails, some may have been stored: the client
	 * retries the whole batch and the worker drops the duplicates.
	 */
	public void publish(List<EventMessage> messages) {
		try {
			CompletableFuture<?>[] sends = messages.stream()
					.map(m -> kafka.send(CommonConfig.RAW_TOPIC, m.key(), m.toBytes()))
					.toArray(CompletableFuture[]::new);
			CompletableFuture.allOf(sends).get(properties.kafkaAckTimeout().toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new NotAcknowledgedException(e);
		}
		catch (Exception e) {
			throw new NotAcknowledgedException(e);
		}
	}

	public static class NotAcknowledgedException extends RuntimeException {
		NotAcknowledgedException(Throwable cause) {
			super("Kafka did not acknowledge the events", cause);
		}
	}
}
