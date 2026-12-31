package dev.jesusmarentes.accountpulse;

import static org.assertj.core.api.Assertions.assertThat;

import dev.jesusmarentes.accountpulse.config.OptionalRedis;
import dev.jesusmarentes.accountpulse.query.QueryCache;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

class QueryCacheTest extends IntegrationTest {

	private final AtomicInteger queries = new AtomicInteger();
	@Autowired
	StringRedisTemplate redis;

	private String get(QueryCache cache, UUID workspace, Object... parameters) {
		return cache.get(workspace, "test", parameters, queries::incrementAndGet);
	}

	@Test
	void answersExpireAndAreNotSharedBetweenWorkspaces() throws Exception {
		QueryCache cache = new QueryCache(new OptionalRedis(redis), Duration.ofMillis(300));
		UUID one = UUID.randomUUID();
		assertThat(get(cache, one, "a", 1)).isEqualTo("1");
		assertThat(get(cache, one, "a", 1)).isEqualTo("1");
		assertThat(get(cache, one, "a", 2)).isEqualTo("2");
		assertThat(get(cache, UUID.randomUUID(), "a", 1)).isEqualTo("3");
		assertThat(redis.keys("query:" + one + ":*")).hasSize(2).allMatch(key -> redis.getExpire(key) >= 0);
		Thread.sleep(350);
		assertThat(get(cache, one, "a", 1)).isEqualTo("4");
	}

	@Test
	void withoutRedisEveryAnswerIsComputed() {
		var nowhere = new LettuceConnectionFactory("localhost", 1);
		nowhere.afterPropertiesSet();
		nowhere.start();
		try {
			QueryCache cache = new QueryCache(new OptionalRedis(new StringRedisTemplate(nowhere)), Duration.ofMinutes(1));
			UUID workspace = UUID.randomUUID();
			assertThat(get(cache, workspace)).isEqualTo("1");
			assertThat(get(cache, workspace)).isEqualTo("2");
		}
		finally {
			nowhere.destroy();
		}
	}
}
