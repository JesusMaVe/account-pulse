package dev.jesusmarentes.accountpulse.query;

import dev.jesusmarentes.accountpulse.config.AppProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Read-only queries for the dashboard. The Workspace comes from the server's configuration and never from the
 * request, because there is no login yet (#23). Terms such as Declining are defined in GLOSSARY.md.
 */
@Component
@Profile("api")
public class ActivityQueries {

	private final JdbcClient jdbc;
	private final Clock clock;
	private final String workspaceSlug;

	ActivityQueries(JdbcClient jdbc, Clock clock, AppProperties properties) {
		this.jdbc = jdbc;
		this.clock = clock;
		this.workspaceSlug = properties.dashboardWorkspace();
	}

	/** The latest 28 complete Days and the 28 before them. */
	public record Periods(LocalDate previousFrom, LocalDate previousTo, LocalDate currentFrom, LocalDate currentTo) {
		static Periods before(LocalDate today) {
			return new Periods(today.minusDays(56), today.minusDays(29), today.minusDays(28), today.minusDays(1));
		}
	}

	public record DayActivity(LocalDate day, long events, long activeUsers) {
	}

	public record Option(String id, String name) {
	}

	public record Overview(String workspace, LocalDate today, Periods periods, List<String> events,
			List<Option> accounts) {
	}

	public record AccountRow(String id, String name, long activeUsers, long previousActiveUsers, boolean declining,
			Instant lastActiveAt) {
	}

	public record AccountPage(List<AccountRow> accounts, long total, int page, int size) {
	}

	public record FeatureUse(String name, String status, long events, long previousEvents, long users,
			Instant firstUsedAt) {
	}

	public record UserActivity(String id, long events, LocalDate lastActiveDay) {
	}

	public record AccountDetails(AccountRow account, Instant firstActiveAt, Periods periods, List<DayActivity> days,
			List<FeatureUse> features, List<UserActivity> users) {
	}

	private static final String ACCOUNTS = """
			WITH activity AS (
			    SELECT account_id,
			           count(DISTINCT user_id) FILTER (WHERE day >= :currentFrom) AS active,
			           count(DISTINCT user_id) FILTER (WHERE day < :currentFrom) AS previous
			    FROM daily_activity
			    WHERE workspace_id = :workspace AND day BETWEEN :previousFrom AND :currentTo
			    GROUP BY account_id
			), rows AS (
			    SELECT a.account_id, coalesce(a.name, a.account_id) AS name, a.first_active_at, a.last_active_at,
			           coalesce(active, 0) AS active, coalesce(previous, 0) AS previous,
			           coalesce(previous >= 3 AND (previous - active) * 10 >= previous * 3, false) AS declining
			    FROM accounts a LEFT JOIN activity USING (account_id)
			    WHERE a.workspace_id = :workspace
			)
			""";

	public LocalDate today() {
		return LocalDate.now(clock.withZone(ZoneOffset.UTC));
	}

	public Overview overview() {
		UUID workspace = workspace();
		return new Overview(
				jdbc.sql("SELECT name FROM workspaces WHERE id = ?").param(workspace).query(String.class).single(),
				today(), Periods.before(today()),
				jdbc.sql("SELECT DISTINCT feature FROM feature_first_uses WHERE workspace_id = ? ORDER BY 1")
						.param(workspace).query(String.class).list(),
				jdbc.sql("""
						SELECT account_id AS id, coalesce(name, account_id) AS name FROM accounts
						WHERE workspace_id = ? ORDER BY 2, 1 LIMIT 1000""").param(workspace)
						.query((rs, row) -> new Option(rs.getString("id"), rs.getString("name"))).list());
	}

	/** One row per Day, including those with no activity. Null filters match everything. */
	public List<DayActivity> trends(LocalDate from, LocalDate to, String event, String account) {
		return jdbc.sql("""
				SELECT d::date AS day, coalesce(sum(a.events), 0) AS events, count(DISTINCT a.user_id) AS active
				FROM generate_series(:from::timestamp, :to::timestamp, interval '1 day') d
				LEFT JOIN daily_activity a ON a.day = d::date AND a.workspace_id = :workspace
				     AND a.day BETWEEN :from AND :to
				     AND (:event::text IS NULL OR a.event_name = :event)
				     AND (:account::text IS NULL OR a.account_id = :account)
				GROUP BY 1 ORDER BY 1""")
				.param("from", from).param("to", to).param("workspace", workspace()).param("event", event)
				.param("account", account)
				.query((rs, row) -> new DayActivity(rs.getObject("day", LocalDate.class), rs.getLong("events"),
						rs.getLong("active")))
				.list();
	}

	/** Declining Accounts come sorted by the size of the drop; all Accounts, by name. */
	public AccountPage accounts(boolean onlyDeclining, int page, int size) {
		Map<String, Object> params = params();
		long total = jdbc.sql(ACCOUNTS + "SELECT count(*) FROM rows WHERE declining OR NOT :onlyDeclining")
				.params(params).param("onlyDeclining", onlyDeclining).query(Long.class).single();
		List<AccountRow> rows = jdbc.sql(ACCOUNTS + """
				SELECT * FROM rows WHERE declining OR NOT :onlyDeclining
				ORDER BY CASE WHEN :onlyDeclining THEN active::numeric / previous END, name, account_id
				LIMIT :size OFFSET :offset""")
				.params(params).param("onlyDeclining", onlyDeclining).param("size", size)
				.param("offset", (long) (page - 1) * size)
				.query((rs, row) -> accountRow(rs)).list();
		return new AccountPage(rows, total, page, size);
	}

	public Optional<AccountDetails> account(String id) {
		Map<String, Object> params = params();
		params.put("account", id);
		record Found(AccountRow row, Instant firstActiveAt) {
		}
		Optional<Found> found = jdbc.sql(ACCOUNTS + "SELECT * FROM rows WHERE account_id = :account").params(params)
				.query((rs, row) -> new Found(accountRow(rs), instant(rs, "first_active_at"))).optional();
		if (found.isEmpty()) {
			return Optional.empty();
		}
		Periods periods = Periods.before(today());
		List<FeatureUse> features = jdbc.sql("""
				SELECT f.feature, f.first_used_at,
				       coalesce(sum(d.events) FILTER (WHERE d.day >= :currentFrom), 0) AS events,
				       coalesce(sum(d.events) FILTER (WHERE d.day < :currentFrom), 0) AS previous,
				       count(DISTINCT d.user_id) FILTER (WHERE d.day >= :currentFrom) AS users
				FROM feature_first_uses f
				LEFT JOIN daily_activity d ON d.workspace_id = f.workspace_id AND d.account_id = f.account_id
				     AND d.event_name = f.feature AND d.day BETWEEN :previousFrom AND :currentTo
				WHERE f.workspace_id = :workspace AND f.account_id = :account
				GROUP BY f.feature, f.first_used_at ORDER BY events DESC, previous DESC, f.feature""").params(params)
				.query((rs, row) -> {
					Instant first = instant(rs, "first_used_at");
					long events = rs.getLong("events");
					long previous = rs.getLong("previous");
					return new FeatureUse(rs.getString("feature"), status(first, events, previous, periods), events,
							previous, rs.getLong("users"), first);
				}).list();
		List<UserActivity> users = jdbc.sql("""
				SELECT user_id, coalesce(sum(events) FILTER (WHERE day BETWEEN :currentFrom AND :currentTo), 0) AS events,
				       max(day) AS last_day
				FROM daily_activity WHERE workspace_id = :workspace AND account_id = :account
				GROUP BY user_id ORDER BY events DESC, last_day DESC, user_id LIMIT 100""").params(params)
				.query((rs, row) -> new UserActivity(rs.getString("user_id"), rs.getLong("events"),
						rs.getObject("last_day", LocalDate.class))).list();
		return Optional.of(new AccountDetails(found.get().row, found.get().firstActiveAt, periods,
				trends(periods.previousFrom, periods.currentTo, null, id), features, users));
	}

	private static String status(Instant firstUsed, long events, long previous, Periods periods) {
		LocalDate firstDay = firstUsed.atOffset(ZoneOffset.UTC).toLocalDate();
		if (!firstDay.isBefore(periods.currentFrom)) {
			return "adopted";
		}
		if (events > 0) {
			return "used";
		}
		return previous > 0 ? "dropped" : "unused";
	}

	private Map<String, Object> params() {
		Periods periods = Periods.before(today());
		Map<String, Object> params = new java.util.HashMap<>();
		params.put("workspace", workspace());
		params.put("previousFrom", periods.previousFrom);
		params.put("currentFrom", periods.currentFrom);
		params.put("currentTo", periods.currentTo);
		return params;
	}

	private UUID workspace() {
		return jdbc.sql("SELECT id FROM workspaces WHERE slug = ?").param(workspaceSlug).query(UUID.class).optional()
				.orElseThrow(() -> new IllegalStateException("The dashboard workspace does not exist: " + workspaceSlug));
	}

	private static AccountRow accountRow(java.sql.ResultSet rs) throws java.sql.SQLException {
		return new AccountRow(rs.getString("account_id"), rs.getString("name"), rs.getLong("active"),
				rs.getLong("previous"), rs.getBoolean("declining"), instant(rs, "last_active_at"));
	}

	private static Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
		return rs.getObject(column, OffsetDateTime.class).toInstant();
	}
}
