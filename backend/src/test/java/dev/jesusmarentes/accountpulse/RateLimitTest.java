package dev.jesusmarentes.accountpulse;

import static org.assertj.core.api.Assertions.assertThat;

import dev.jesusmarentes.accountpulse.config.AppProperties;
import dev.jesusmarentes.accountpulse.config.AppProperties.Limit;
import dev.jesusmarentes.accountpulse.config.OptionalRedis;
import dev.jesusmarentes.accountpulse.ingest.ApiKey;
import dev.jesusmarentes.accountpulse.ingest.RateLimiter;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;

class RateLimitTest extends IntegrationTest {

	@Autowired
	StringRedisTemplate redis;
	@Autowired
	@Qualifier("redis")
	GenericContainer<?> redisContainer;

	private RateLimiter limiter(int perSecond, int burst) {
		Limit limit = new Limit(perSecond, burst);
		return new RateLimiter(new OptionalRedis(redis), new AppProperties(null, null, null, null, null, null, 0, 0, limit, limit));
	}

	private static ApiKey newKey() {
		return new ApiKey(UUID.randomUUID(), UUID.randomUUID(), false, Set.of());
	}

	@Test
	void severalInstancesShareOneExactCount() throws Exception {
		List<RateLimiter> instances = List.of(limiter(1, 50), limiter(1, 50));
		ApiKey key = newKey();
		int passed = 0;
		long start = System.nanoTime();
		ExecutorService threads = Executors.newFixedThreadPool(16);
		try {
			List<Future<Duration>> results = new ArrayList<>();
			for (int i = 0; i < 400; i++) {
				RateLimiter instance = instances.get(i % 2);
				results.add(threads.submit(() -> instance.check(key)));
			}
			for (Future<Duration> result : results) {
				passed += result.get().isZero() ? 1 : 0;
			}
		}
		finally {
			threads.shutdown();
		}
		// One more passes for each second the test took.
		assertThat(passed).isBetween(50, 51 + (int) Duration.ofNanos(System.nanoTime() - start).toSeconds());
		assertThat(instances.get(0).check(newKey())).isZero();
	}

	@Test
	void theLimitRecoversAfterTheWaitItAsksFor() throws Exception {
		RateLimiter limiter = limiter(5, 1);
		ApiKey key = newKey();
		assertThat(limiter.check(key)).isZero();
		Duration wait = limiter.check(key);
		assertThat(wait).isBetween(Duration.ofMillis(1), Duration.ofMillis(200));
		Thread.sleep(wait.toMillis());
		assertThat(limiter.check(key)).isZero();
	}

	@Test
	void aKeyOverTheLimitGets429() throws Exception {
		String key = key(workspace("limited"), "ingestion", "https://app.example.com");
		HttpResponse<String> response = null;
		for (int i = 0; i < 1000 && (response == null || response.statusCode() != 429); i++) {
			response = post(key, "{}", "Origin", "https://app.example.com");
		}
		assertThat(response.statusCode()).isEqualTo(429);
		assertThat(response.headers().firstValue("Retry-After")).hasValue("1");
		assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).hasValue("https://app.example.com");
	}

	@Test
	void eventsAreAcceptedWhileRedisDoesNotAnswer() throws Exception {
		UUID ws = workspace("no-redis");
		String key = key(ws, "ingestion");
		var docker = redisContainer.getDockerClient();
		docker.pauseContainerCmd(redisContainer.getContainerId()).exec();
		try {
			long start = System.nanoTime();
			for (int i = 0; i < 20; i++) {
				assertThat(post(key, batch(event(UUID.randomUUID(), NOW, "acme", "u1", "login"))).statusCode()).isEqualTo(202);
			}
			// Only the first one waits for the timeout.
			assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
		}
		finally {
			docker.unpauseContainerCmd(redisContainer.getContainerId()).exec();
		}
		await(() -> events(ws) == 20);
		UUID id = jdbc.sql("SELECT id FROM api_keys WHERE workspace_id = ?").param(ws).query(UUID.class).single();
		redis.delete("rate:" + id);
		await(() -> {
			post(key, "{}");
			return redis.hasKey("rate:" + id);
		});
	}
}
