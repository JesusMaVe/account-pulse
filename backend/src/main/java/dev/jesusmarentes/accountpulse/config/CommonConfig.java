package dev.jesusmarentes.accountpulse.config;

import java.time.Clock;
import java.time.Duration;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class CommonConfig {

	public static final String RAW_TOPIC = "events.raw";
	public static final String DEAD_LETTER_TOPIC = "events.dlt";

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

	@Bean
	@Profile("!admin")
	NewTopic rawTopic(AppProperties properties) {
		return topic(RAW_TOPIC, properties.partitions(), Duration.ofDays(3));
	}

	/** Kept longer than the raw topic, to leave time to look into invalid messages. */
	@Bean
	@Profile("!admin")
	NewTopic deadLetterTopic() {
		return topic(DEAD_LETTER_TOPIC, 1, Duration.ofDays(14));
	}

	private static NewTopic topic(String name, int partitions, Duration retention) {
		return TopicBuilder.name(name).partitions(partitions).replicas(1)
				.config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(retention.toMillis()))
				.build();
	}
}
