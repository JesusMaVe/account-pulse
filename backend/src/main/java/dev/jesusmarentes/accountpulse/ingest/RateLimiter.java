package dev.jesusmarentes.accountpulse.ingest;

import dev.jesusmarentes.accountpulse.config.AppProperties;
import dev.jesusmarentes.accountpulse.config.AppProperties.Limit;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Limits how often each key can send. If Redis does not answer, requests pass: losing Events is worse than going
 * without a limit for a while.
 */
@Component
@Profile("api")
public class RateLimiter {

	private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);
	private static final long PAUSE_NANOS = Duration.ofSeconds(5).toNanos();

	/**
	 * Redis stores the moment when the key will have its whole burst back, and each request moves it forward. Returns
	 * the milliseconds to wait, or 0 if the request can pass. Redis runs a script without interruption and its clock
	 * is the only one used, so several instances of the API share one exact count.
	 */
	private static final RedisScript<Long> SCRIPT = RedisScript.of("""
			local time = redis.call('TIME')
			local now = time[1] * 1000000 + time[2]
			local interval = 1000000 / ARGV[1]
			local full = math.max(tonumber(redis.call('GET', KEYS[1]) or 0), now)
			local wait = full - now - interval * (ARGV[2] - 1)
			if wait > 0 then
			  return math.ceil(wait / 1000)
			end
			full = full + interval
			redis.call('SET', KEYS[1], string.format('%.0f', full), 'PX', math.ceil((full - now) / 1000))
			return 0""", Long.class);

	private final StringRedisTemplate redis;
	private final AppProperties properties;
	private volatile Long pausedAt;

	public RateLimiter(StringRedisTemplate redis, AppProperties properties) {
		this.redis = redis;
		this.properties = properties;
	}

	/** How long the client has to wait, or zero if the request can pass. */
	public Duration check(ApiKey key) {
		Limit limit = key.isImport() ? properties.importLimit() : properties.ingestionLimit();
		return check(key.id(), limit);
	}

	Duration check(UUID key, Limit limit) {
		// Without this pause, every request would wait for the timeout during an outage.
		Long paused = pausedAt;
		if (paused != null && System.nanoTime() - paused < PAUSE_NANOS) {
			return Duration.ZERO;
		}
		try {
			Long wait = redis.execute(SCRIPT, List.of("rate:" + key), String.valueOf(limit.perSecond()),
					String.valueOf(limit.burst()));
			pausedAt = null;
			return Duration.ofMillis(wait);
		}
		catch (DataAccessException e) {
			pausedAt = System.nanoTime();
			log.warn("Redis did not answer, so there is no rate limit for now: {}", e.toString());
			return Duration.ZERO;
		}
	}
}
