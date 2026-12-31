package dev.jesusmarentes.accountpulse;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Checks the dashboard against results calculated by hand from fixed-dataset.csv, sent through the API. */
class DashboardTest extends IntegrationTest {

	@BeforeEach
	void importDataset() throws Exception {
		if (jdbc.sql("SELECT count(*) FROM workspaces WHERE slug = 'demo'").query(Long.class).single() > 0) {
			send("/api/demo", "");
			return;
		}
		UUID ws = workspace("demo");
		member("demo@example.com", ws);
		send("/api/demo", "");
		List<String> events = new ArrayList<>();
		for (String line : Files.readAllLines(Path.of("src/test/resources/fixed-dataset.csv"))) {
			if (!line.startsWith("#")) {
				String[] f = line.split(",");
				events.add("""
						{"event_id":"%s","occurred_at":"%s","account_id":"%s","user_id":"%s","name":"%s"}""".formatted(
						UUID.nameUUIDFromBytes(line.getBytes(StandardCharsets.UTF_8)), f[0], f[1], f[2], f[3]));
			}
		}
		assertThat(post(key(ws, "import"), batch(events)).statusCode()).isEqualTo(202);
		await(() -> events(ws) == 37);
		// Another workspace with the same account must not show up anywhere.
		UUID other = workspace("other");
		post(key(other, "ingestion"), batch(event(UUID.randomUUID(), NOW, "acme", "intruder", "login")));
		await(() -> events(other) == 1);
	}

	@Test
	void trendsFillEmptyDaysAndCountEachUserOnce() throws Exception {
		// On 06-10, u1 acts in acme and cobalt: 11 events, 10 users.
		assertThat(days(get("/api/trends?from=2027-06-10&to=2027-06-15", 200))).containsExactly("2027-06-10 11 10",
				"2027-06-11 0 0", "2027-06-12 0 0", "2027-06-13 0 0", "2027-06-14 2 2", "2027-06-15 1 1");
		assertThat(days(get("/api/trends?from=2027-05-17&to=2027-05-18&account=acme&event=report.created", 200)))
				.containsExactly("2027-05-17 0 0", "2027-05-18 1 1");
		get("/api/trends?from=2027-06-15&to=2027-06-14", 400);
		get("/api/trends?from=2020-01-01&to=2027-06-14", 400);
	}

	@Test
	void listsDecliningAccountsByTheSizeOfTheDrop() throws Exception {
		// acme 4 to 2, borealis 10 to 7 (exactly 30%). Not cobalt, 4 to 3; nor delta, which started from 2.
		JsonNode page = get("/api/accounts?declining=true", 200);
		assertThat(page.get("total").intValue()).isEqualTo(2);
		assertThat(accounts(page)).containsExactly("acme 4>2 true", "borealis 10>7 true");
		assertThat(accounts(get("/api/accounts?declining=true&size=1&page=2", 200))).containsExactly("borealis 10>7 true");
		assertThat(get("/api/accounts?declining=true&page=9", 200).get("total").intValue()).isEqualTo(2);
		get("/api/accounts?size=101", 400);
	}

	@Test
	void sortsAndSearchesAccounts() throws Exception {
		String acme = "acme 4>2 true";
		String borealis = "borealis 10>7 true";
		String cobalt = "cobalt 4>3 false";
		String delta = "delta 2>0 false";
		assertThat(accounts(get("/api/accounts", 200))).containsExactly(delta, acme, borealis, cobalt);
		assertThat(accounts(get("/api/accounts?sort=name", 200))).containsExactly(acme, borealis, cobalt, delta);
		assertThat(accounts(get("/api/accounts?sort=-users", 200))).containsExactly(borealis, cobalt, acme, delta);
		assertThat(accounts(get("/api/accounts?search=%20REAL", 200))).containsExactly(borealis);
		assertThat(accounts(get("/api/accounts?search=%25", 200))).isEmpty();
		assertThat(accounts(get("/api/accounts?search=delta&declining=true", 200))).isEmpty();
		get("/api/accounts?sort=name;drop", 400);
		get("/api/accounts?search=%00", 400);
		get("/api/account?id=%00", 400);
		get("/api/trends?from=2027-06-01&to=2027-06-02&event=%00", 400);
		get("/api/trends?from=%2B999999999-01-01&to=%2B999999999-01-02", 400);
	}

	@Test
	void showsWeeksAndTotals() throws Exception {
		assertThat(stream(get("/api/accounts?search=acme", 200).get("accounts").get(0).get("weeks")).map(JsonNode::intValue))
				.containsExactly(1, 1, 1, 1, 1, 0, 0, 2);
		// u1 acts in acme and cobalt, and counts once.
		assertThat(get("/api/overview", 200).get("summary").toString()).isEqualTo(
				"{\"activeUsers\":11,\"previousActiveUsers\":20,\"events\":14,\"previousEvents\":21,\"accounts\":4,\"declining\":2}");
	}

	@Test
	void showsTheDetailsOfAnAccount() throws Exception {
		JsonNode details = get("/api/account?id=acme", 200);
		assertThat(details.get("account").get("lastActiveAt").stringValue()).isEqualTo("2027-06-15T10:00:00Z");
		assertThat(details.get("firstActiveAt").stringValue()).isEqualTo("2027-04-19T23:59:59Z");
		assertThat(details.get("days").size()).isEqualTo(56);
		assertThat(stream(details.get("features")).map(f -> f.get("name").stringValue() + " "
				+ f.get("status").stringValue() + " " + f.get("previousEvents") + ">" + f.get("events")))
				.containsExactly("report.created used 3>3", "invite.sent adopted 0>1", "dashboard.viewed dropped 1>0",
						"report.exported dropped 1>0");
		assertThat(stream(details.get("users")).map(u -> u.get("id").stringValue() + " " + u.get("events")))
				.containsExactly("u1 3", "u2 1", "u3 0", "u4 0", "u5 0");
		get("/api/account?id=nope", 404);
	}

	@Test
	void funnelsAndRetentionCheckWhatTheyReceive() throws Exception {
		String range = "&from=2027-06-01&to=2027-06-07";
		assertThat(get("/api/funnel?step=nothing&step=at.all" + range, 200).size()).isEqualTo(2);
		assertThat(get("/api/retention?weeks=3", 200).size()).isEqualTo(3);
		get("/api/funnel?step=login" + range, 400);
		get("/api/funnel?step=a&step=b&by=team" + range, 400);
		get("/api/funnel?step=a&step=b&window=91" + range, 400);
		get("/api/retention?weeks=53", 400);
	}

	@Test
	void browsersGetTheNewPageAfterADeployment() throws Exception {
		// A page that is kept too long asks for scripts that the new version no longer has.
		for (String path : List.of("/", "/trends", "/account?id=acme", "/funnel", "/retention")) {
			HttpResponse<String> page = revalidate(path);
			assertThat(page.statusCode()).as(path).isEqualTo(200);
			assertThat(page.headers().firstValue("Cache-Control")).as(path).hasValue("no-cache");
			assertThat(page.headers().firstValue("Last-Modified")).as(path).isEmpty();
		}
		assertThat(http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/assets/index-test.js")).build(),
				HttpResponse.BodyHandlers.ofString()).headers().firstValue("Cache-Control").orElseThrow())
				.contains("max-age=31536000", "immutable");
	}

	private HttpResponse<String> revalidate(String path) throws Exception {
		return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
				.header("If-Modified-Since", "Fri, 01 Feb 1980 00:00:00 GMT").build(), HttpResponse.BodyHandlers.ofString());
	}

	private static java.util.stream.Stream<JsonNode> stream(JsonNode array) {
		return StreamSupport.stream(array.spliterator(), false);
	}

	private static List<String> days(JsonNode days) {
		return stream(days).map(d -> d.get("day").stringValue() + " " + d.get("events") + " " + d.get("activeUsers")).toList();
	}

	private static List<String> accounts(JsonNode page) {
		return stream(page.get("accounts")).map(a -> a.get("id").stringValue() + " " + a.get("previousActiveUsers") + ">"
				+ a.get("activeUsers") + " " + a.get("declining")).toList();
	}
}
