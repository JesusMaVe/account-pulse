package dev.jesusmarentes.accountpulse.config;

import java.time.Duration;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Redis for what can go on without it. */
@Component
@Profile("api")
public class OptionalRedis {

	private static final Logger log = LoggerFactory.getLogger(OptionalRedis.class);
	private static final long PAUSE_NANOS = Duration.ofSeconds(5).toNanos();

	private final StringRedisTemplate redis;
	private volatile Long pausedAt;

	public OptionalRedis(StringRedisTemplate redis) {
		this.redis = redis;
	}

	/**
	 * Returns the fallback if Redis does not answer. After a failure it leaves Redis alone for a while. Otherwise,
	 * every request would wait for the timeout during an outage.
	 */
	public <T> T call(Function<StringRedisTemplate, T> action, T fallback) {
		Long paused = pausedAt;
		if (paused != null && System.nanoTime() - paused < PAUSE_NANOS) {
			return fallback;
		}
		try {
			T result = action.apply(redis);
			pausedAt = null;
			return result;
		}
		catch (DataAccessException e) {
			pausedAt = System.nanoTime();
			log.warn("Redis did not answer, so there is no rate limit or cache for now: {}", e.toString());
			return fallback;
		}
	}
}
