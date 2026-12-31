package dev.jesusmarentes.accountpulse.query;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** How many Accounts or End Users complete a list of steps in order. */
@Component
@Profile("api")
public class FunnelQueries {

	private final JdbcClient jdbc;
	private final DashboardWorkspace workspaces;

	public FunnelQueries(JdbcClient jdbc, DashboardWorkspace workspaces) {
		this.jdbc = jdbc;
		this.workspaces = workspaces;
	}

	public enum Unit {
		ACCOUNT, USER
	}

	/** Conversion is the part of those in the first step who got here; droppedOff, how many of the previous step did not. */
	public record Step(String event, long count, double conversion, long droppedOff) {
	}

	/**
	 * The first step must fall between two Days. The rest must come later, in order, within the window that starts
	 * with it; they can fall after the last Day. Any Event can happen in between.
	 *
	 * <p>Each Event of step k gets the start of the latest attempt that reached it: the greatest start among the
	 * earlier Events of step k-1, if it is still inside the window. The latest start leaves the most time for the
	 * following steps, so it is the only one worth keeping, and one pass over the sorted Events per step is enough.
	 */
	@Transactional(readOnly = true)
	public List<Step> funnel(UUID workspace, List<String> events, LocalDate from, LocalDate to, int windowDays, Unit unit) {
		Map<String, Object> params = new HashMap<>();
		params.put("workspace", workspaces.enter(workspace));
		params.put("names", events);
		params.put("from", from.atStartOfDay().atOffset(ZoneOffset.UTC));
		params.put("until", to.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC));
		params.put("window", windowDays);
		// An End User can belong to several Accounts, and the steps of an attempt must happen in the same one.
		String attempt = unit == Unit.ACCOUNT ? "account_id" : "account_id, user_id";
		String query = """
				SELECT account_id, user_id, name, occurred_at,
				       CASE WHEN name = :step1 AND occurred_at < :until THEN occurred_at END AS start1
				FROM events
				WHERE workspace_id = :workspace AND name IN (:names)
				  AND occurred_at >= :from AND occurred_at < :until::timestamptz + make_interval(days => :window)""";
		StringBuilder counts = new StringBuilder();
		String counted = unit == Unit.ACCOUNT ? "account_id" : "user_id";
		for (int k = 1; k <= events.size(); k++) {
			params.put("step" + k, events.get(k - 1));
			counts.append(k == 1 ? "" : ", ").append("count(DISTINCT ").append(counted).append(") FILTER (WHERE start")
					.append(k).append(" IS NOT NULL)");
			if (k > 1) {
				// GROUPS leaves out Events with the same time: neither came first.
				query = """
						SELECT *, CASE WHEN name = :step%1$d AND occurred_at <= previous%1$d + make_interval(days => :window)
						               THEN previous%1$d END AS start%1$d
						FROM (SELECT *, max(start%2$d) OVER (PARTITION BY %3$s ORDER BY occurred_at
						                 GROUPS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS previous%1$d
						      FROM (%4$s) s%2$d) p%1$d""".formatted(k, k - 1, attempt, query);
			}
		}
		List<Long> reached = jdbc.sql("SELECT " + counts + " FROM (" + query + ") attempts").params(params)
				.query((rs, row) -> {
					List<Long> values = new ArrayList<>();
					for (int k = 1; k <= events.size(); k++) {
						values.add(rs.getLong(k));
					}
					return values;
				}).single();
		List<Step> steps = new ArrayList<>();
		for (int i = 0; i < events.size(); i++) {
			long first = reached.get(0);
			steps.add(new Step(events.get(i), reached.get(i), first == 0 ? 0 : (double) reached.get(i) / first,
					i == 0 ? 0 : reached.get(i - 1) - reached.get(i)));
		}
		return steps;
	}
}
