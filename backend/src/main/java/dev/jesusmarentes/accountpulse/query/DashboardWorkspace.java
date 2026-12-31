package dev.jesusmarentes.accountpulse.query;

import dev.jesusmarentes.accountpulse.config.AppProperties;
import dev.jesusmarentes.accountpulse.config.CurrentWorkspace;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** The Workspace that the dashboard shows. It comes from the server's configuration until there is a login (#23). */
@Component
@Profile("api")
public class DashboardWorkspace {

	private final JdbcTemplate jdbc;
	private final String slug;

	@Autowired
	DashboardWorkspace(JdbcTemplate jdbc, AppProperties properties) {
		this(jdbc, properties.dashboardWorkspace());
	}

	public DashboardWorkspace(JdbcTemplate jdbc, String slug) {
		this.jdbc = jdbc;
		this.slug = slug;
	}

	UUID id() {
		return jdbc.queryForList("SELECT id FROM workspaces WHERE slug = ?", UUID.class, slug).stream().findFirst()
				.orElseThrow(() -> new IllegalStateException("The dashboard workspace does not exist: " + slug));
	}

	/** Also lets the current transaction see it: every query needs its ID, so none can forget. */
	UUID enter() {
		UUID id = id();
		CurrentWorkspace.set(jdbc, id);
		// Until the transaction ends. A plan made without the dates expects a few rows instead of hundreds of thousands,
		// and with little memory the users are sorted on disk.
		jdbc.queryForList(
				"SELECT set_config('plan_cache_mode', 'force_custom_plan', true), set_config('work_mem', '16MB', true)");
		return id;
	}
}
