package dev.jesusmarentes.accountpulse.worker;

import dev.jesusmarentes.accountpulse.config.CurrentWorkspace;
import dev.jesusmarentes.accountpulse.event.Event;
import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores Events and everything derived from them in one transaction. Only rows actually inserted are counted.
 *
 * <p>Two consumers can update the same Account at once, so every statement writes its rows in a fixed order and the
 * statements always run in the same order. Otherwise they could deadlock.
 */
@Component
@Profile("worker")
public class EventStore {

	private final JdbcTemplate jdbc;

	EventStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	private record Inserted(String accountId, String userId, String name, Instant occurredAt) {
	}

	private record Day(LocalDate day, String accountId, String userId, String name) implements Comparable<Day> {
		private static final Comparator<Day> ORDER = Comparator.comparing(Day::day).thenComparing(Day::accountId)
				.thenComparing(Day::userId).thenComparing(Day::name);

		@Override
		public int compareTo(Day other) {
			return ORDER.compare(this, other);
		}
	}

	private record Use(String accountId, String name) implements Comparable<Use> {
		private static final Comparator<Use> ORDER = Comparator.comparing(Use::accountId).thenComparing(Use::name);

		@Override
		public int compareTo(Use other) {
			return ORDER.compare(this, other);
		}
	}

	/** Returns how many Events were new. */
	@Transactional
	public int store(UUID workspaceId, Collection<Event> events) {
		CurrentWorkspace.set(jdbc, workspaceId);
		List<Inserted> inserted = insertEvents(workspaceId, events);
		if (inserted.isEmpty()) {
			return 0;
		}
		Map<String, Instant> firstByAccount = new TreeMap<>();
		Map<String, Instant> lastByAccount = new TreeMap<>();
		Map<String, Instant> firstByUser = new TreeMap<>();
		Map<Use, Instant> firstUses = new TreeMap<>();
		Map<Day, Long> days = new TreeMap<>();
		for (Inserted e : inserted) {
			firstByAccount.merge(e.accountId, e.occurredAt, EventStore::earliest);
			lastByAccount.merge(e.accountId, e.occurredAt, (a, b) -> a.isAfter(b) ? a : b);
			firstByUser.merge(e.userId, e.occurredAt, EventStore::earliest);
			firstUses.merge(new Use(e.accountId, e.name), e.occurredAt, EventStore::earliest);
			days.merge(new Day(e.occurredAt.atOffset(ZoneOffset.UTC).toLocalDate(), e.accountId, e.userId, e.name), 1L,
					Long::sum);
		}
		update("""
				INSERT INTO accounts AS t (workspace_id, account_id, first_active_at, last_active_at)
				SELECT ?, * FROM unnest(?::text[], ?::timestamptz[], ?::timestamptz[])
				ON CONFLICT (workspace_id, account_id) DO UPDATE
				SET first_active_at = least(t.first_active_at, excluded.first_active_at),
				    last_active_at = greatest(t.last_active_at, excluded.last_active_at)
				WHERE excluded.first_active_at < t.first_active_at OR excluded.last_active_at > t.last_active_at""",
				workspaceId, column("text", firstByAccount.keySet(), k -> k),
				column("timestamptz", firstByAccount.values(), EventStore::timestamp),
				column("timestamptz", lastByAccount.values(), EventStore::timestamp));
		update("""
				INSERT INTO end_users AS t (workspace_id, user_id, first_active_at)
				SELECT ?, * FROM unnest(?::text[], ?::timestamptz[])
				ON CONFLICT (workspace_id, user_id) DO UPDATE SET first_active_at = excluded.first_active_at
				WHERE excluded.first_active_at < t.first_active_at""",
				workspaceId, column("text", firstByUser.keySet(), k -> k),
				column("timestamptz", firstByUser.values(), EventStore::timestamp));
		update("""
				INSERT INTO feature_first_uses AS t (workspace_id, account_id, feature, first_used_at)
				SELECT ?, * FROM unnest(?::text[], ?::text[], ?::timestamptz[])
				ON CONFLICT (workspace_id, account_id, feature) DO UPDATE SET first_used_at = excluded.first_used_at
				WHERE excluded.first_used_at < t.first_used_at""",
				workspaceId, column("text", firstUses.keySet(), Use::accountId),
				column("text", firstUses.keySet(), Use::name),
				column("timestamptz", firstUses.values(), EventStore::timestamp));
		update("""
				INSERT INTO daily_activity AS t (workspace_id, day, account_id, user_id, event_name, events)
				SELECT ?, * FROM unnest(?::date[], ?::text[], ?::text[], ?::text[], ?::bigint[])
				ON CONFLICT (workspace_id, day, account_id, user_id, event_name)
				DO UPDATE SET events = t.events + excluded.events""",
				workspaceId, column("date", days.keySet(), d -> d.day.toString()),
				column("text", days.keySet(), Day::accountId), column("text", days.keySet(), Day::userId),
				column("text", days.keySet(), Day::name), column("bigint", days.values(), n -> n));
		return inserted.size();
	}

	private List<Inserted> insertEvents(UUID workspaceId, Collection<Event> events) {
		List<Event> sorted = new ArrayList<>(events);
		sorted.sort(Comparator.comparing(Event::eventId).thenComparing(Event::occurredAt));
		return jdbc.query(connection -> prepare(connection, """
				INSERT INTO events (workspace_id, event_id, occurred_at, name, user_id, account_id, properties)
				SELECT ?, * FROM unnest(?::uuid[], ?::timestamptz[], ?::text[], ?::text[], ?::text[], ?::jsonb[])
				ON CONFLICT DO NOTHING
				RETURNING account_id, user_id, name, occurred_at""",
				workspaceId, column("uuid", sorted, Event::eventId),
				column("timestamptz", sorted, e -> timestamp(e.occurredAt())), column("text", sorted, Event::name),
				column("text", sorted, Event::userId), column("text", sorted, Event::accountId),
				column("jsonb", sorted, e -> e.properties().toString())),
				(rs, row) -> new Inserted(rs.getString(1), rs.getString(2), rs.getString(3),
						rs.getObject(4, OffsetDateTime.class).toInstant()));
	}

	private record Column(String type, Object[] values) {
	}

	private static <T> Column column(String type, Collection<T> rows, Function<T, Object> value) {
		return new Column(type, rows.stream().map(value).toArray());
	}

	private void update(String sql, UUID workspaceId, Column... columns) {
		jdbc.update(connection -> prepare(connection, sql, workspaceId, columns));
	}

	private static PreparedStatement prepare(Connection connection, String sql, UUID workspaceId, Column... columns)
			throws SQLException {
		PreparedStatement statement = connection.prepareStatement(sql);
		statement.setObject(1, workspaceId);
		for (int i = 0; i < columns.length; i++) {
			Array array = connection.createArrayOf(columns[i].type, columns[i].values);
			statement.setArray(i + 2, array);
		}
		return statement;
	}

	private static String timestamp(Instant instant) {
		return instant.toString();
	}

	private static Instant earliest(Instant a, Instant b) {
		return a.isBefore(b) ? a : b;
	}
}
