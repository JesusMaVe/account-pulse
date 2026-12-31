package dev.jesusmarentes.accountpulse.query;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only queries for the dashboard. Terms such as Declining are defined in GLOSSARY.md.
 */
@Component
@Profile("api")
public class ActivityQueries {

	private final JdbcClient jdbc;
	private final Clock clock;
	private final DashboardWorkspace workspaces;

	ActivityQueries(JdbcClient jdbc, Clock clock, DashboardWorkspace workspaces) {
		this.jdbc = jdbc;
		this.clock = clock;
		this.workspaces = workspaces;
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

	public record Summary(long activeUsers, long previousActiveUsers, long events, long previousEvents, long accounts,
			long declining) {
	}

	public record Overview(String workspace, LocalDate today, Periods periods, Summary summary, List<String> events,
			List<Option> accounts) {
	}

	public record AccountRow(String id, String name, long activeUsers, long previousActiveUsers, boolean declining,
			Instant lastActiveAt) {
	}

	/** An Account with its Active End Users in each of the 8 weeks that the two periods cover. */
	public record ListedAccount(String id, String name, long activeUsers, long previousActiveUsers, boolean declining,
			Instant lastActiveAt, long[] weeks) {
	}

	/** Accounts without a previous period have no change, so they go last. */
	static final Map<String, String> SORTS = Map.of("change", "active::numeric / nullif(previous, 0)", "name", "lower(name)",
			"users", "active", "previous", "previous", "last", "last_active_at");

	public record AccountPage(List<ListedAccount> accounts, long total, int page, int size) {
	}

	public record FeatureUse(String name, String status, long events, long previousEvents, long users,
			Instant firstUsedAt) {
	}

	public record UserActivity(String id, long events, LocalDate lastActiveDay) {
	}

	public record AccountDetails(AccountRow account, Instant firstActiveAt, Periods periods, List<DayActivity> days,
			List<FeatureUse> features, List<UserActivity> users) {
	}

	/** Groups by End User before counting, which is much faster than counting distinct ones: see bench/queries. */
	private static final String ACCOUNTS = """
			WITH by_user AS (
			    SELECT account_id, user_id, sum(events) FILTER (WHERE day >= :currentFrom) AS events,
			           sum(events) FILTER (WHERE day < :currentFrom) AS previous_events
			    FROM daily_activity
			    WHERE workspace_id = :workspace AND day BETWEEN :previousFrom AND :currentTo
			    GROUP BY account_id, user_id
			), activity AS (
			    SELECT account_id, count(events) AS active, count(previous_events) AS previous
			    FROM by_user GROUP BY account_id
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

	@Transactional(readOnly = true)
	public Overview overview(UUID workspace) {
		workspaces.enter(workspace);
		return new Overview(
				jdbc.sql("SELECT name FROM workspaces WHERE id = ?").param(workspace).query(String.class).single(),
				today(), Periods.before(today()), summary(workspace),
				jdbc.sql("SELECT DISTINCT feature FROM feature_first_uses WHERE workspace_id = ? ORDER BY 1")
						.param(workspace).query(String.class).list(),
				jdbc.sql("""
						SELECT account_id AS id, coalesce(name, account_id) AS name FROM accounts
						WHERE workspace_id = ? ORDER BY 2, 1 LIMIT 1000""").param(workspace)
						.query((rs, row) -> new Option(rs.getString("id"), rs.getString("name"))).list());
	}

	private Summary summary(UUID workspace) {
		return jdbc.sql(ACCOUNTS + """
				SELECT count(DISTINCT user_id) FILTER (WHERE events IS NOT NULL) AS active,
				       count(DISTINCT user_id) FILTER (WHERE previous_events IS NOT NULL) AS previous,
				       coalesce(sum(events), 0) AS events, coalesce(sum(previous_events), 0) AS previous_events,
				       (SELECT count(*) FROM rows) AS accounts,
				       (SELECT count(*) FROM rows WHERE declining) AS declining
				FROM by_user""").params(params(workspace))
				.query((rs, row) -> new Summary(rs.getLong("active"), rs.getLong("previous"), rs.getLong("events"),
						rs.getLong("previous_events"), rs.getLong("accounts"), rs.getLong("declining")))
				.single();
	}

	/** One row per Day, including those with no activity. Null filters match everything. */
	@Transactional(readOnly = true)
	public List<DayActivity> trends(UUID workspace, LocalDate from, LocalDate to, String event, String account) {
		return jdbc.sql("""
				WITH by_user AS (
				    SELECT day, user_id, sum(events) AS events FROM daily_activity
				    WHERE workspace_id = :workspace AND day BETWEEN :from AND :to
				      AND (:event::text IS NULL OR event_name = :event)
				      AND (:account::text IS NULL OR account_id = :account)
				    GROUP BY day, user_id
				), by_day AS (
				    SELECT day, sum(events) AS events, count(*) AS active FROM by_user GROUP BY day
				)
				SELECT d::date AS day, coalesce(events, 0) AS events, coalesce(active, 0) AS active
				FROM generate_series(:from::timestamp, :to::timestamp, interval '1 day') d
				LEFT JOIN by_day ON by_day.day = d::date
				ORDER BY 1""")
				.param("from", from).param("to", to).param("workspace", workspaces.enter(workspace)).param("event", event)
				.param("account", account)
				.query((rs, row) -> new DayActivity(rs.getObject("day", LocalDate.class), rs.getLong("events"),
						rs.getLong("active")))
				.list();
	}

	/** Sorted by one of SORTS, descending if it starts with a minus sign. The search looks in names and IDs. */
	@Transactional(readOnly = true)
	public AccountPage accounts(UUID workspace, boolean onlyDeclining, String search, String sort, int page, int size) {
		Map<String, Object> params = params(workspace);
		params.put("onlyDeclining", onlyDeclining);
		params.put("search", search);
		String matches = """
				FROM rows WHERE (declining OR NOT :onlyDeclining)
				     AND (strpos(lower(name), lower(:search)) > 0 OR strpos(lower(account_id), lower(:search)) > 0)
				""";
		boolean descending = sort.startsWith("-");
		String order = SORTS.get(descending ? sort.substring(1) : sort) + (descending ? " DESC" : " ASC");
		AtomicLong total = new AtomicLong();
		List<AccountRow> rows = jdbc.sql(ACCOUNTS + "SELECT *, count(*) OVER () AS total " + matches + "ORDER BY " + order
				+ " NULLS LAST, name, account_id LIMIT :size OFFSET :offset")
				.params(params).param("size", size).param("offset", (long) (page - 1) * size)
				.query((rs, row) -> {
					total.set(rs.getLong("total"));
					return accountRow(rs);
				}).list();
		if (rows.isEmpty() && page > 1) {
			// Past the last page there is no row to say how many there are.
			total.set(jdbc.sql(ACCOUNTS + "SELECT count(*) " + matches).params(params).query(Long.class).single());
		}
		Map<String, long[]> weeks = weeks(rows.stream().map(AccountRow::id).toList(), params);
		return new AccountPage(rows.stream().map(a -> new ListedAccount(a.id, a.name, a.activeUsers,
				a.previousActiveUsers, a.declining, a.lastActiveAt, weeks.get(a.id))).toList(), total.get(), page, size);
	}

	private Map<String, long[]> weeks(List<String> accounts, Map<String, Object> params) {
		Map<String, long[]> weeks = new LinkedHashMap<>();
		accounts.forEach(id -> weeks.put(id, new long[8]));
		if (!accounts.isEmpty()) {
			jdbc.sql("""
					SELECT account_id, (day - :previousFrom::date) / 7 AS week, count(DISTINCT user_id) AS active
					FROM daily_activity
					WHERE workspace_id = :workspace AND account_id IN (:accounts)
					     AND day BETWEEN :previousFrom AND :currentTo
					GROUP BY 1, 2""").params(params).param("accounts", accounts)
					.query(rs -> {
						weeks.get(rs.getString("account_id"))[rs.getInt("week")] = rs.getLong("active");
					});
		}
		return weeks;
	}

	@Transactional(readOnly = true)
	public Optional<AccountDetails> account(UUID workspace, String id) {
		Map<String, Object> params = params(workspace);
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
				trends(workspace, periods.previousFrom, periods.currentTo, null, id), features, users));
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

	private Map<String, Object> params(UUID workspace) {
		Periods periods = Periods.before(today());
		Map<String, Object> params = new java.util.HashMap<>();
		params.put("workspace", workspaces.enter(workspace));
		params.put("previousFrom", periods.previousFrom);
		params.put("currentFrom", periods.currentFrom);
		params.put("currentTo", periods.currentTo);
		return params;
	}

	private static AccountRow accountRow(java.sql.ResultSet rs) throws java.sql.SQLException {
		return new AccountRow(rs.getString("account_id"), rs.getString("name"), rs.getLong("active"),
				rs.getLong("previous"), rs.getBoolean("declining"), instant(rs, "last_active_at"));
	}

	private static Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
		return rs.getObject(column, OffsetDateTime.class).toInstant();
	}
}
