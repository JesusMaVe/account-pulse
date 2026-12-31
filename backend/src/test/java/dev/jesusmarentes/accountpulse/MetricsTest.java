package dev.jesusmarentes.accountpulse;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class MetricsTest extends IntegrationTest {

	@Autowired
	MeterRegistry metrics;

	private double count(String name) {
		return metrics.find("accountpulse.events." + name).counters().stream().mapToDouble(Counter::count).sum();
	}

	@Test
	void countsWhatHappensToEachEvent() throws Exception {
		double accepted = count("accepted");
		double rejected = count("rejected");
		double stored = count("stored");
		double duplicates = count("duplicates");
		String key = key(workspace("metrics"), "ingestion");
		String event = event(UUID.randomUUID(), NOW, "acme", "u1", "login");
		post(key, batch(event, event(UUID.randomUUID(), NOW, "acme", "u2", "login"), "{}"));
		post(key, batch(event));
		await(() -> count("stored") + count("duplicates") == stored + duplicates + 3);
		assertThat(count("accepted") - accepted).isEqualTo(3);
		assertThat(count("rejected") - rejected).isEqualTo(1);
		assertThat(count("stored") - stored).isEqualTo(2);
		assertThat(metrics.get("accountpulse.events.delay").timer().count()).isPositive();
	}

	@Test
	void metricsAreNotPublicByDefault() throws Exception {
		for (String path : new String[] {"/actuator/prometheus", "/actuator/metrics", "/actuator/env"}) {
			assertThat(http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
					HttpResponse.BodyHandlers.ofString()).statusCode()).as(path).isEqualTo(404);
		}
	}
}
