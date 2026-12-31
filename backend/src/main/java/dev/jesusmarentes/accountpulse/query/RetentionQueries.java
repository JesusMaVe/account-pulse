package dev.jesusmarentes.accountpulse.query;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Which part of the Accounts that started in the same week come back in the following ones. */
@Component
@Profile("api")
public class RetentionQueries {

	private final JdbcClient jdbc;
	private final Clock clock;
	private final DashboardWorkspace workspaces;

	public RetentionQueries(JdbcClient jdbc, Clock clock, DashboardWorkspace workspaces) {
		this.jdbc = jdbc;
		this.clock = clock;
		this.workspaces = workspaces;
	}

	/** Active Accounts of a cohort in one week. The last week has not ended, so its number can still grow. */
	public record Week(long accounts, boolean ended) {
	}

	/** The Accounts whose first activity was in the week that starts this Monday. Weeks go from that one to today's. */
	public record Cohort(LocalDate monday, long accounts, List<Week> weeks) {
	}

	/** The cohorts of the latest weeks, including the current one and those with no Accounts. */
	@Transactional(readOnly = true)
	public List<Cohort> retention(UUID workspace, int cohorts) {
		LocalDate currentWeek = LocalDate.now(clock.withZone(ZoneOffset.UTC))
				.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
		LocalDate first = currentWeek.minusWeeks(cohorts - 1);
		TreeMap<LocalDate, Cohort> result = new TreeMap<>();
		jdbc.sql("""
				WITH members AS (
				    SELECT account_id, date_trunc('week', first_active_at AT TIME ZONE 'UTC')::date AS cohort
				    FROM accounts
				    WHERE workspace_id = :workspace AND first_active_at >= :first::date::timestamp AT TIME ZONE 'UTC'
				), sizes AS (
				    SELECT cohort, count(*) AS size FROM members GROUP BY cohort
				), active AS (
				    SELECT cohort, date_trunc('week', day::timestamp)::date AS week, count(DISTINCT account_id) AS accounts
				    FROM members JOIN daily_activity USING (account_id)
				    WHERE workspace_id = :workspace AND day >= :first
				    GROUP BY 1, 2
				)
				SELECT c::date AS cohort, w::date AS week, coalesce(size, 0) AS size, coalesce(accounts, 0) AS accounts
				FROM generate_series(:first::timestamp, :current::timestamp, interval '1 week') c
				JOIN generate_series(:first::timestamp, :current::timestamp, interval '1 week') w ON w >= c
				LEFT JOIN sizes ON sizes.cohort = c::date
				LEFT JOIN active ON active.cohort = c::date AND active.week = w::date
				ORDER BY 1, 2""")
				.param("workspace", workspaces.enter(workspace)).param("first", first).param("current", currentWeek)
				.query(rs -> {
					LocalDate cohort = rs.getObject("cohort", LocalDate.class);
					long size = rs.getLong("size");
					result.computeIfAbsent(cohort, monday -> new Cohort(monday, size, new ArrayList<>())).weeks()
							.add(new Week(rs.getLong("accounts"), rs.getObject("week", LocalDate.class).isBefore(currentWeek)));
				});
		return List.copyOf(result.values());
	}
}
