package dev.jesusmarentes.accountpulse.query;

import dev.jesusmarentes.accountpulse.config.CurrentWorkspace;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** The Workspace that a Member is looking at. */
@Component
@Profile("api")
public class DashboardWorkspace {

	private final JdbcTemplate jdbc;

	public DashboardWorkspace(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * The one with this slug, or the first by name if it is null. Empty if the Member does not belong to it. Checked on
	 * every request, so removing a Member takes effect at once.
	 */
	Optional<UUID> find(String email, String slug) {
		return jdbc.queryForList("""
				SELECT w.id FROM workspaces w JOIN workspace_members wm ON wm.workspace_id = w.id
				JOIN members m ON m.id = wm.member_id
				WHERE m.email = ? AND w.slug = coalesce(?::text, w.slug) ORDER BY w.name, w.slug LIMIT 1""", UUID.class,
				email, slug).stream().findFirst();
	}

	/** Lets the current transaction see it. Returns the ID, for the query that follows. */
	UUID enter(UUID id) {
		CurrentWorkspace.set(jdbc, id);
		// Until the transaction ends. A plan made without the dates expects a few rows instead of hundreds of thousands,
		// and with little memory the users are sorted on disk.
		jdbc.queryForList(
				"SELECT set_config('plan_cache_mode', 'force_custom_plan', true), set_config('work_mem', '16MB', true)");
		return id;
	}
}
