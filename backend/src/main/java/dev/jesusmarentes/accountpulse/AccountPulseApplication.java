package dev.jesusmarentes.accountpulse;

import dev.jesusmarentes.accountpulse.config.AppProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/** Starts as the API or as the worker depending on the active profile: {@code api}, {@code worker} or {@code admin}. */
@SpringBootApplication
@EnableConfigurationProperties(AppProperties.class)
public class AccountPulseApplication {

	public static void main(String[] args) {
		SpringApplication.run(AccountPulseApplication.class, args);
	}
}
