package dev.jesusmarentes.accountpulse.query;

import dev.jesusmarentes.accountpulse.config.AppProperties;
import dev.jesusmarentes.accountpulse.config.OptionalRedis;
import java.time.Duration;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.DigestUtils;
import tools.jackson.databind.json.JsonMapper;

/** Keeps the dashboard's answers in Redis for a short time, as JSON. Each Workspace has its own keys. */
@Component
@Profile("api")
public class QueryCache {

	private static final JsonMapper JSON = JsonMapper.shared();

	private final OptionalRedis redis;
	private final Duration ttl;

	@Autowired
	QueryCache(OptionalRedis redis, AppProperties properties) {
		this(redis, properties.queryCacheTtl());
	}

	public QueryCache(OptionalRedis redis, Duration ttl) {
		this.redis = redis;
		this.ttl = ttl;
	}

	/** The parameters must include everything that changes the answer, apart from the Workspace. */
	public String get(UUID workspace, String query, Object[] parameters, Supplier<?> answer) {
		if (ttl.isZero()) {
			return JSON.writeValueAsString(answer.get());
		}
		// Hashed because the parameters come from the reader and can be long.
		String key = "query:" + workspace + ":" + query + ":" + DigestUtils.md5DigestAsHex(JSON.writeValueAsBytes(parameters));
		String cached = redis.call(r -> r.opsForValue().get(key), null);
		if (cached != null) {
			return cached;
		}
		String json = JSON.writeValueAsString(answer.get());
		redis.call(r -> {
			r.opsForValue().set(key, json, ttl);
			return null;
		}, null);
		return json;
	}
}
