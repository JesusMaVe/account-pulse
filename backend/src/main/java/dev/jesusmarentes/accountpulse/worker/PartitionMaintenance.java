package dev.jesusmarentes.accountpulse.worker;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Keeps partitions for the last 13 months and the next 2. */
@Configuration
@EnableScheduling
@Profile("worker")
public class PartitionMaintenance {

	private static final Logger log = LoggerFactory.getLogger(PartitionMaintenance.class);

	private final JdbcClient jdbc;
	private final Clock clock;

	PartitionMaintenance(JdbcClient jdbc, Clock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	@Bean
	ApplicationRunner createPartitionsOnStart() {
		return args -> createPartitions();
	}

	@Scheduled(cron = "0 15 0 * * *", zone = "UTC")
	public void createPartitions() {
		LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
		int created = jdbc.sql("SELECT ensure_event_partitions(?, ?)").param(today.minusMonths(13))
				.param(today.plusMonths(2)).query(Integer.class).single();
		log.info("Created {} event partitions", created);
	}
}
