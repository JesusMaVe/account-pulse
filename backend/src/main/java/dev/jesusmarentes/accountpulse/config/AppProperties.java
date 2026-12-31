package dev.jesusmarentes.accountpulse.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("accountpulse")
public record AppProperties(
		String demoMember,
		boolean secureCookies,
		Duration queryCacheTtl,
		Duration keyCacheTtl,
		Duration kafkaAckTimeout,
		Duration retryInitial,
		Duration retryMax,
		int workerConcurrency,
		int partitions,
		Limit ingestionLimit,
		Limit importLimit,
		Limit loginLimit) {

	/** How many requests can pass per second, and at once after a quiet period. */
	public record Limit(int perSecond, int burst) {
	}
}
