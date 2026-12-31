package dev.jesusmarentes.accountpulse.ingest;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import dev.jesusmarentes.accountpulse.config.AppProperties;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Finds keys by hash. The short cache bounds how long a revoked key keeps working. */
@Component
@Profile("api")
public class ApiKeys {

	private final JdbcClient jdbc;
	private final Cache<String, Optional<ApiKey>> cache;

	ApiKeys(JdbcClient jdbc, AppProperties properties) {
		this.jdbc = jdbc;
		this.cache = Caffeine.newBuilder().expireAfterWrite(properties.keyCacheTtl()).maximumSize(10_000).build();
	}

	public Optional<ApiKey> find(String key) {
		byte[] hash = ApiKey.hash(key);
		return cache.get(HexFormat.of().formatHex(hash), ignored -> load(hash));
	}

	private Optional<ApiKey> load(byte[] hash) {
		return jdbc.sql("""
				SELECT id, workspace_id, permission, allowed_origins FROM api_keys
				WHERE key_hash = ? AND revoked_at IS NULL""")
				.param(hash)
				.query((rs, row) -> new ApiKey(rs.getObject("id", UUID.class), rs.getObject("workspace_id", UUID.class),
						rs.getString("permission").equals("import"),
						Set.copyOf(Arrays.asList((String[]) rs.getArray("allowed_origins").getArray()))))
				.optional();
	}
}
