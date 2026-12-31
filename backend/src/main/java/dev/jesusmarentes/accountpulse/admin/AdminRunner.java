package dev.jesusmarentes.accountpulse.admin;

import dev.jesusmarentes.accountpulse.ingest.ApiKey;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Server-side commands, run with bin/admin. */
@Component
@Profile("admin")
public class AdminRunner implements ApplicationRunner {

	private static final String USAGE = """
			Commands:
			  create-workspace <slug> <name>
			  create-key <workspace> ingestion <origin>[,<origin>...]
			  create-key <workspace> import
			  revoke-key <prefix>
			  set-account-names <workspace> <file.json>   {"account_id": "Name", ...}
			  rebuild-rollups <workspace>""";

	private final JdbcClient jdbc;

	AdminRunner(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	@Transactional
	public void run(ApplicationArguments arguments) throws Exception {
		List<String> args = arguments.getNonOptionArgs();
		System.out.println(execute(args));
	}

	public String execute(List<String> args) throws Exception {
		String command = args.isEmpty() ? "" : args.get(0);
		int count = args.size() - 1;
		if (command.equals("create-workspace") && count == 2) {
			jdbc.sql("INSERT INTO workspaces (slug, name) VALUES (?, ?)").param(args.get(1)).param(args.get(2)).update();
			return "Created workspace " + args.get(1);
		}
		if (command.equals("create-key") && (count == 3 && args.get(2).equals("ingestion")
				|| count == 2 && args.get(2).equals("import"))) {
			return createKey(workspace(args.get(1)), args.get(2),
					count == 3 ? args.get(3).split(",") : new String[0]);
		}
		if (command.equals("revoke-key") && count == 1) {
			int revoked = jdbc.sql("UPDATE api_keys SET revoked_at = now() WHERE prefix = ? AND revoked_at IS NULL")
					.param(args.get(1)).update();
			if (revoked == 0) {
				throw new IllegalArgumentException("There is no active key with prefix " + args.get(1));
			}
			return "Revoked. It stops working in less than a minute";
		}
		if (command.equals("set-account-names") && count == 2) {
			UUID workspaceId = workspace(args.get(1));
			JsonNode names = JsonMapper.shared().readTree(Files.readString(Path.of(args.get(2))));
			int updated = 0;
			for (var entry : names.properties()) {
				updated += jdbc.sql("UPDATE accounts SET name = ? WHERE workspace_id = ? AND account_id = ?")
						.param(entry.getValue().asString()).param(workspaceId).param(entry.getKey()).update();
			}
			return "Named " + updated + " of " + names.size() + " accounts. The rest have no events yet";
		}
		if (command.equals("rebuild-rollups") && count == 1) {
			return "Rebuilt " + jdbc.sql("SELECT rebuild_daily_activity(?)").param(workspace(args.get(1)))
					.query(Long.class).single() + " rows";
		}
		throw new IllegalArgumentException(USAGE);
	}

	private String createKey(UUID workspaceId, String permission, String[] origins) {
		for (String origin : origins) {
			URI uri = URI.create(origin);
			if (uri.getScheme() == null || uri.getHost() == null
					|| !origin.equals(uri.getScheme() + "://" + uri.getRawAuthority())) {
				throw new IllegalArgumentException("Not an origin, such as https://app.example.com: " + origin);
			}
		}
		String key = ApiKey.generate(permission.equals("import"));
		String prefix = key.substring(0, ApiKey.PREFIX_LENGTH);
		jdbc.sql("""
				INSERT INTO api_keys (workspace_id, prefix, key_hash, permission, allowed_origins)
				VALUES (?, ?, ?, ?, ?::text[])""")
				.param(workspaceId).param(prefix).param(ApiKey.hash(key)).param(permission)
				.param("{" + String.join(",", Arrays.asList(origins)) + "}").update();
		return "Key: " + key + "\nPrefix: " + prefix + "\nThe key is not stored and cannot be shown again";
	}

	private UUID workspace(String slug) {
		return jdbc.sql("SELECT id FROM workspaces WHERE slug = ?").param(slug).query(UUID.class).optional()
				.orElseThrow(() -> new IllegalArgumentException("There is no workspace " + slug));
	}
}
