package dev.jesusmarentes.accountpulse;

import static org.assertj.core.api.Assertions.assertThat;

import dev.jesusmarentes.accountpulse.event.Event;
import dev.jesusmarentes.accountpulse.query.DashboardWorkspace;
import dev.jesusmarentes.accountpulse.query.FunnelQueries;
import dev.jesusmarentes.accountpulse.query.FunnelQueries.Step;
import dev.jesusmarentes.accountpulse.query.FunnelQueries.Unit;
import dev.jesusmarentes.accountpulse.query.RetentionQueries;
import dev.jesusmarentes.accountpulse.query.RetentionQueries.Cohort;
import dev.jesusmarentes.accountpulse.worker.EventStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

class FunnelAndRetentionTest extends IntegrationTest {

	private static final LocalDate FROM = LocalDate.parse("2027-06-01");
	private static final LocalDate TO = LocalDate.parse("2027-06-07");

	@Autowired
	EventStore store;
	@Autowired
	JdbcTemplate app;
	@Autowired
	Clock clock;
	@Autowired
	TransactionTemplate transaction;

	@Test
	void funnelsMatchTheResultsCalculatedByHand() throws Exception {
		store("funnel", Files.readAllLines(Path.of("src/test/resources/fixed-funnel.csv")).stream());
		List<String> steps = List.of("signup", "invite", "report");
		assertThat(funnel(steps, Unit.ACCOUNT)).containsExactly(new Step("signup", 7, 1, 0),
				new Step("invite", 5, 5 / 7.0, 2), new Step("report", 2, 2 / 7.0, 3));
		assertThat(funnel(steps, Unit.USER)).containsExactly(new Step("signup", 7, 1, 0),
				new Step("invite", 4, 4 / 7.0, 3), new Step("report", 1, 1 / 7.0, 3));
		// A repeated step needs two events: only gamma and delta signed up twice.
		assertThat(funnel(List.of("signup", "signup"), Unit.ACCOUNT)).extracting(Step::count).containsExactly(7L, 2L);
		assertThat(funnel(List.of("nothing", "signup"), Unit.ACCOUNT)).extracting(Step::conversion)
				.containsExactly(0.0, 0.0);
	}

	@Test
	void retentionMatchesTheResultsCalculatedByHand() {
		// Today is Tuesday 2027-06-15, so the current week started on the 14th.
		store("retention", Stream.of(
				"2027-05-24T00:00:00Z,r1,u,login", "2027-05-30T23:59:59Z,r1,u,login", "2027-06-07T10:00:00Z,r1,u,login",
				"2027-05-30T23:59:59Z,r2,u,login", "2027-05-31T00:00:00Z,r2,u,login",
				"2027-05-23T23:59:59Z,r3,u,login", "2027-06-01T10:00:00Z,r3,u,login",
				"2027-06-07T10:00:00Z,r4,u,login", "2027-06-14T10:00:00Z,r4,u,login"));
		List<Cohort> cohorts = transaction.execute(status -> new RetentionQueries(JdbcClient.create(app), clock,
				new DashboardWorkspace(app, "retention")).retention(4));
		// A star marks the week that has not ended.
		assertThat(cohorts).extracting(c -> c.monday() + " " + c.accounts() + ": " + c.weeks().stream()
				.map(w -> w.accounts() + (w.ended() ? "" : "*")).collect(Collectors.joining(" ")))
				.containsExactly("2027-05-24 2: 2 1 1 0*", "2027-05-31 0: 0 0 0*", "2027-06-07 1: 1 1*",
						"2027-06-14 0: 0*");
	}

	@Test
	void theApiChecksWhatItReceives() throws Exception {
		if (jdbc.sql("SELECT count(*) FROM workspaces WHERE slug = 'demo'").query(Long.class).single() == 0) {
			workspace("demo");
		}
		String range = "&from=2027-06-01&to=2027-06-07";
		assertThat(get("/api/funnel?step=nothing&step=at.all" + range, 200).size()).isEqualTo(2);
		assertThat(get("/api/retention?weeks=3", 200).size()).isEqualTo(3);
		get("/api/funnel?step=login" + range, 400);
		get("/api/funnel?step=a&step=b&by=team" + range, 400);
		get("/api/funnel?step=a&step=b&window=91" + range, 400);
		get("/api/retention?weeks=53", 400);
	}

	private List<Step> funnel(List<String> steps, Unit unit) {
		return transaction.execute(status -> new FunnelQueries(JdbcClient.create(app), new DashboardWorkspace(app, "funnel"))
				.funnel(steps, FROM, TO, 7, unit));
	}

	private void store(String slug, Stream<String> lines) {
		UUID ws = workspace(slug);
		store.store(ws, lines.filter(line -> !line.startsWith("#")).map(line -> line.split(","))
				.map(f -> new Event(UUID.randomUUID(), f[3], Instant.parse(f[0]), f[2], f[1],
						JsonMapper.shared().createObjectNode())).toList());
	}
}
