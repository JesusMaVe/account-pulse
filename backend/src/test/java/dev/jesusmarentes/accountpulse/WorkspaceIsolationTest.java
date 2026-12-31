package dev.jesusmarentes.accountpulse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.jesusmarentes.accountpulse.config.CurrentWorkspace;
import dev.jesusmarentes.accountpulse.event.Event;
import dev.jesusmarentes.accountpulse.worker.EventStore;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** What the application's own connections can see when a query forgets to filter by Workspace. */
class WorkspaceIsolationTest extends IntegrationTest {

	private static final List<String> TABLES = List.of("events", "accounts", "end_users", "feature_first_uses",
			"daily_activity");

	@Autowired
	JdbcTemplate app;
	@Autowired
	TransactionTemplate transaction;
	@Autowired
	EventStore store;

	@Test
	void aQuerySeesOnlyTheWorkspaceOfItsTransaction() {
		UUID one = workspace("isolated-one");
		UUID two = workspace("isolated-two");
		store.store(one, List.of(newEvent("a")));
		store.store(two, List.of(newEvent("b"), newEvent("c")));
		for (String table : TABLES) {
			String rows = "SELECT count(DISTINCT workspace_id) FROM " + table;
			// Also proves that the previous transaction left nothing in the pooled connection.
			assertThat(app.queryForObject(rows, Long.class)).as(table).isZero();
			transaction.executeWithoutResult(status -> {
				CurrentWorkspace.set(app, one);
				assertThat(app.queryForList("SELECT DISTINCT workspace_id FROM " + table, UUID.class)).as(table)
						.containsExactly(one);
			});
		}
	}

	@Test
	void writingToAnotherWorkspaceOrReadingAPartitionFails() {
		UUID one = workspace("writes-one");
		UUID two = workspace("writes-two");
		assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
			CurrentWorkspace.set(app, one);
			app.update("INSERT INTO accounts VALUES (?, 'x', null, now(), now())", two);
		})).isInstanceOf(DataAccessException.class).hasMessageContaining("row-level security");
		assertThatThrownBy(() -> app.queryForList("SELECT * FROM events_2027_06"))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("permission denied");
		assertThatThrownBy(() -> CurrentWorkspace.set(app, one)).isInstanceOf(IllegalStateException.class);
	}

	/** Fails when a new table with a workspace_id has no policy and is not one of the known exceptions. */
	@Test
	void everyTableWithCustomerDataHasAPolicy() {
		assertThat(jdbc.sql("""
				SELECT c.relname FROM pg_class c JOIN pg_attribute a ON a.attrelid = c.oid
				WHERE a.attname = 'workspace_id' AND c.relkind IN ('r', 'p') AND NOT c.relispartition
				  AND NOT (c.relrowsecurity AND EXISTS (SELECT FROM pg_policy p WHERE p.polrelid = c.oid))
				ORDER BY 1""").query(String.class).list()).containsExactly("api_keys", "workspace_members");
		assertThat(app.queryForObject("""
				SELECT rolsuper OR rolbypassrls OR EXISTS (SELECT FROM pg_class WHERE relowner = r.oid)
				FROM pg_roles r WHERE rolname = current_user""", Boolean.class)).isFalse();
	}

	private static Event newEvent(String account) {
		return new Event(UUID.randomUUID(), "login", NOW, "u1", account, JsonMapper.shared().createObjectNode());
	}
}
