package dev.jesusmarentes.accountpulse.ingest;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.jesusmarentes.accountpulse.config.AppProperties;
import dev.jesusmarentes.accountpulse.event.Event;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import dev.jesusmarentes.accountpulse.event.EventMessage;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

class EventPublisherTest {

	/** Nothing listens on port 1. EventsController turns this exception into a 503. */
	@Test
	void failsWhenKafkaDoesNotAcknowledge() {
		var factory = new DefaultKafkaProducerFactory<String, byte[]>(Map.of("bootstrap.servers", "localhost:1",
				"max.block.ms", 300), new StringSerializer(), new ByteArraySerializer());
		var properties = new AppProperties("", true, Duration.ZERO, Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofSeconds(1),
				Duration.ofSeconds(1), 1, 1, null, null, null);
		var publisher = new EventPublisher(new KafkaTemplate<>(factory), properties);
		var event = new Event(UUID.randomUUID(), "login", Instant.now(), "u1", "acme", JsonMapper.shared().createObjectNode());
		assertThatThrownBy(() -> publisher.publish(List.of(new EventMessage(UUID.randomUUID(), event))))
				.isInstanceOf(EventPublisher.NotAcknowledgedException.class);
		factory.destroy();
	}
}
