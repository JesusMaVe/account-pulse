package dev.jesusmarentes.accountpulse.worker;

import dev.jesusmarentes.accountpulse.config.AppProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

@Configuration
@Profile("worker")
class WorkerConfig {

	/**
	 * Spring Kafka gives up after a few attempts and skips the messages, which would lose Events that the API already
	 * accepted. Here retries never end. If the handler still tries to give up, because it considers an exception
	 * fatal, the recoverer throws so the offset does not advance.
	 */
	@Bean
	DefaultErrorHandler errorHandler(AppProperties properties) {
		ExponentialBackOff backOff = new ExponentialBackOff(properties.retryInitial().toMillis(), 2);
		backOff.setMaxInterval(properties.retryMax().toMillis());
		return new DefaultErrorHandler((message, exception) -> {
			throw new IllegalStateException("Messages are never skipped", exception);
		}, backOff);
	}
}
