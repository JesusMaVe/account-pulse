package dev.jesusmarentes.accountpulse.ingest;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import dev.jesusmarentes.accountpulse.config.AppProperties;
import java.time.Duration;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Finds keys by hash. The short cache bounds how long a revoked key keeps working.
 *
 * <p>If PostgreSQL is down, a key keeps its last known answer: nobody can revoke it meanwhile, and its Events only
 * need Kafka. For a moment after a failure PostgreSQL is not asked again, or every request would wait for it.
 */
@Component
@Profile("api")
public class ApiKeys {

	private static final Logger log = LoggerFactory.getLogger(ApiKeys.class);
	private static final long PAUSE_NANOS = Duration.ofSeconds(2).toNanos();

	private static final class Entry {
		private final ReentrantLock refreshing = new ReentrantLock();
		private volatile Optional<ApiKey> key;
		private volatile long loadedAt;

		private void set(Optional<ApiKey> key) {
			this.key = key;
			this.loadedAt = System.nanoTime();
		}
	}

	private final JdbcClient jdbc;
	private final long ttlNanos;
	private final Cache<String, Entry> cache = Caffeine.newBuilder().maximumSize(10_000).build();
	private volatile Long failedAt;

	ApiKeys(JdbcClient jdbc, AppProperties properties) {
		this.jdbc = jdbc;
		this.ttlNanos = properties.keyCacheTtl().toNanos();
	}

	/** Throws a DataAccessException if PostgreSQL does not answer and the key had not been used before. */
	public Optional<ApiKey> find(String key) {
		byte[] hash = ApiKey.hash(key);
		String id = HexFormat.of().formatHex(hash);
		Entry entry = cache.getIfPresent(id);
		if (entry == null) {
			entry = new Entry();
			entry.set(load(hash));
			cache.put(id, entry);
		}
		// One request asks again, and the others use the previous answer until it has the new one.
		else if (System.nanoTime() - entry.loadedAt >= ttlNanos && entry.refreshing.tryLock()) {
			try {
				entry.set(load(hash));
			}
			catch (DataAccessException e) {
				log.debug("Using the last known answer for a key", e);
			}
			finally {
				entry.refreshing.unlock();
			}
		}
		return entry.key;
	}

	private Optional<ApiKey> load(byte[] hash) {
		Long failed = failedAt;
		if (failed != null && System.nanoTime() - failed < PAUSE_NANOS) {
			throw new DataAccessResourceFailureException("PostgreSQL failed a moment ago");
		}
		try {
			Optional<ApiKey> found = jdbc.sql("""
					SELECT id, workspace_id, permission, allowed_origins FROM api_keys
					WHERE key_hash = ? AND revoked_at IS NULL""")
					.param(hash)
					.query((rs, row) -> new ApiKey(rs.getObject("id", UUID.class), rs.getObject("workspace_id", UUID.class),
							rs.getString("permission").equals("import"),
							Set.copyOf(Arrays.asList((String[]) rs.getArray("allowed_origins").getArray()))))
					.optional();
			failedAt = null;
			return found;
		}
		catch (DataAccessException e) {
			failedAt = System.nanoTime();
			log.warn("Could not check an API key: {}", e.toString());
			throw e;
		}
	}
}
