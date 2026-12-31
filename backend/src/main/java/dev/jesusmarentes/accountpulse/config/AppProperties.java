package dev.jesusmarentes.accountpulse.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("accountpulse")
public record AppProperties(
		String dashboardWorkspace,
		Duration keyCacheTtl,
		Duration kafkaAckTimeout,
		Duration retryInitial,
		Duration retryMax,
		int workerConcurrency,
		int partitions) {
}
