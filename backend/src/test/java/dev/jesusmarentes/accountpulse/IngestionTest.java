package dev.jesusmarentes.accountpulse;

import static org.assertj.core.api.Assertions.assertThat;

import dev.jesusmarentes.accountpulse.config.CommonConfig;
import dev.jesusmarentes.accountpulse.event.Event;
import dev.jesusmarentes.accountpulse.event.EventMessage;
import dev.jesusmarentes.accountpulse.worker.EventStore;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class IngestionTest extends IntegrationTest {

	@Autowired
	KafkaTemplate<String, byte[]> kafka;
	@Autowired
	KafkaContainer kafkaContainer;
	@Autowired
	PostgreSQLContainer postgres;
	@Autowired
	EventStore store;

	@Test
	void sendingTheSameBatchTwiceStoresAndCountsItOnce() throws Exception {
		UUID ws = workspace("duplicates");
		String key = key(ws, "ingestion");
		String body = batch(event(UUID.randomUUID(), NOW, "acme", "u1", "login"),
				event(UUID.randomUUID(), NOW, "acme", "u1", "login"));
		assertThat(post(key, body).statusCode()).isEqualTo(202);
		assertThat(post(key, body).statusCode()).isEqualTo(202);
		// Same user, so same partition: once this one arrives, the duplicates were already processed.
		post(key, batch(event(UUID.randomUUID(), NOW, "acme", "u1", "last")));
		await(() -> events(ws) >= 3);
		assertThat(events(ws)).isEqualTo(3);
		assertThat(rollup(ws)).containsExactly("2027-06-15|acme|u1|last|1", "2027-06-15|acme|u1|login|2");
	}

	@Test
	void reportsWhichEventsFailAndStoresTheRest() throws Exception {
		UUID ws = workspace("partial");
		String key = key(ws, "ingestion");
		HttpResponse<String> response = post(key, batch(event(UUID.randomUUID(), NOW, "acme", "u1", "login"),
				event(UUID.randomUUID(), NOW, "acme", "ana@example.com", "login"), "{\"name\":\"x\"}"));
		assertThat(response.statusCode()).isEqualTo(202);
		JsonNode result = JsonMapper.shared().readTree(response.body());
		assertThat(result.get("accepted").intValue()).isEqualTo(1);
		assertThat(result.get("rejected").get(0).get("index").intValue()).isEqualTo(1);
		assertThat(result.get("rejected").get(0).get("code").stringValue()).isEqualTo("invalid_user_id");
		assertThat(result.get("rejected").get(1).get("code").stringValue()).isEqualTo("missing_event_id");
		await(() -> events(ws) == 1);

		assertThat(post(key, batch("{}")).statusCode()).isEqualTo(400);
		assertThat(post(key, "{\"events\":[]}").statusCode()).isEqualTo(400);
		assertThat(post(key, "not json").statusCode()).isEqualTo(400);
		assertThat(post(key, " ".repeat(1024 * 1024 + 1)).statusCode()).isEqualTo(413);
	}

	@Test
	void whatTheDatabaseCannotStoreIsRejectedBeforeAcceptingIt() throws Exception {
		UUID ws = workspace("unstorable");
		String good = event(UUID.randomUUID(), NOW, "acme", "u1", "login");
		String[] bad = { "{\"a\":1e400}", "{\"a\":1e200000}", "{\"a\":-1e999999999}", "{\"a\":\"\\ud800\"}" };
		List<String> events = new ArrayList<>(List.of(good));
		for (String properties : bad) {
			events.add("""
					{"event_id":"%s","occurred_at":"%s","account_id":"acme","user_id":"u1","name":"login","properties":%s}"""
					.formatted(UUID.randomUUID(), NOW, properties));
		}
		events.add(event(UUID.randomUUID(), NOW, "acme", "u\\ud83d", "login"));
		var response = post(key(ws, "ingestion"), batch(events));
		assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
		assertThat(response.body()).startsWith("{\"accepted\":1,");
		await(() -> events(ws) == 1);
	}

	@Test
	void theDateWindowDependsOnTheKey() throws Exception {
		UUID ws = workspace("windows");
		String ingestion = key(ws, "ingestion");
		String importKey = key(ws, "import");
		Instant sevenDays = NOW.minus(Duration.ofDays(7));
		Instant twelveMonths = Instant.parse("2026-06-15T12:00:00Z");
		assertThat(sendAt(ingestion, sevenDays)).isEqualTo(202);
		assertThat(sendAt(ingestion, sevenDays.minusMillis(1))).isEqualTo(400);
		assertThat(sendAt(ingestion, NOW.plusSeconds(300))).isEqualTo(202);
		assertThat(sendAt(ingestion, NOW.plusSeconds(301))).isEqualTo(400);
		assertThat(sendAt(importKey, twelveMonths)).isEqualTo(202);
		assertThat(sendAt(importKey, twelveMonths.minusMillis(1))).isEqualTo(400);
		assertThat(sendAt(importKey, NOW.plusSeconds(301))).isEqualTo(400);
	}

	private int sendAt(String key, Instant at) throws Exception {
		return post(key, batch(event(UUID.randomUUID(), at, "acme", "u1", "login"))).statusCode();
	}

	@Test
	void keysAreCheckedAndRevokedKeysStopWorking() throws Exception {
		UUID ws = workspace("keys");
		String key = key(ws, "ingestion", "https://app.example.com");
		String body = batch(event(UUID.randomUUID(), NOW, "acme", "u1", "login"));
		assertThat(post("pub_wrong", body).statusCode()).isEqualTo(401);

		HttpResponse<String> allowed = post(key, body, "Origin", "https://app.example.com");
		assertThat(allowed.statusCode()).isEqualTo(202);
		assertThat(allowed.headers().firstValue("Access-Control-Allow-Origin")).hasValue("https://app.example.com");
		assertThat(post(key, body, "Origin", "https://evil.example.com").statusCode()).isEqualTo(403);
		assertThat(post(key(ws, "import"), body, "Origin", "https://app.example.com").statusCode()).isEqualTo(403);

		HttpResponse<String> preflight = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/events"))
				.method("OPTIONS", HttpRequest.BodyPublishers.noBody()).header("Origin", "https://app.example.com")
				.header("Access-Control-Request-Method", "POST").build(), HttpResponse.BodyHandlers.ofString());
		assertThat(preflight.statusCode()).isEqualTo(204);
		assertThat(preflight.headers().firstValue("Access-Control-Allow-Headers")).hasValue("Authorization, Content-Type");

		jdbc.sql("UPDATE api_keys SET revoked_at = now() WHERE workspace_id = ?").param(ws).update();
		await(() -> post(key, body).statusCode() == 401);
	}

	@Test
	void eventsGoOnlyToTheWorkspaceOfTheKey() throws Exception {
		UUID one = workspace("one");
		UUID two = workspace("two");
		UUID sameId = UUID.randomUUID();
		post(key(one, "ingestion"), batch(event(sameId, NOW, "acme", "u1", "login")));
		post(key(two, "ingestion"), batch(event(sameId, NOW, "acme", "u1", "login")));
		await(() -> events(one) == 1 && events(two) == 1);
	}

	@Test
	void invalidMessagesGoToTheDeadLetterTopicWithoutBlockingThePartition() throws Exception {
		UUID ws = workspace("dead-letter");
		String user = ws + ":u1";
		EventMessage unknownWorkspace = new EventMessage(UUID.randomUUID(), newEvent("acme", "u1", "login", NOW));
		kafka.send(CommonConfig.RAW_TOPIC, user, "not json".getBytes(StandardCharsets.UTF_8)).get();
		kafka.send(CommonConfig.RAW_TOPIC, user, unknownWorkspace.toBytes()).get();
		kafka.send(CommonConfig.RAW_TOPIC, user,
				new EventMessage(ws, newEvent("acme", "u1", "login", NOW)).toBytes()).get();
		await(() -> events(ws) == 1);

		List<String> reasons = new ArrayList<>();
		try (KafkaConsumer<String, byte[]> consumer = new KafkaConsumer<>(
				Map.of("bootstrap.servers", kafkaContainer.getBootstrapServers(), "group.id", "test",
						"auto.offset.reset", "earliest"),
				new StringDeserializer(), new ByteArrayDeserializer())) {
			consumer.subscribe(List.of(CommonConfig.DEAD_LETTER_TOPIC));
			await(() -> {
				for (ConsumerRecord<String, byte[]> message : consumer.poll(Duration.ofMillis(200))) {
					if (user.equals(message.key())) {
						reasons.add(new String(message.headers().lastHeader("reason").value(), StandardCharsets.UTF_8));
					}
				}
				return reasons.size() >= 2;
			});
		}
		assertThat(reasons).hasSize(2);
		assertThat(reasons).anyMatch(r -> r.startsWith("malformed_json"));
		assertThat(reasons).anyMatch(r -> r.startsWith("rejected_by_database"));
	}

	@Test
	void aDatabaseOutageLosesNoAcceptedEvents() throws Exception {
		UUID ws = workspace("outage");
		String key = key(ws, "ingestion");
		post(key, batch(event(UUID.randomUUID(), NOW, "acme", "u0", "login")));
		await(() -> events(ws) == 1);
		long deadLettersBefore = deadLetters();

		String database = postgres.getDatabaseName();
		String adminUrl = postgres.getJdbcUrl().replace("/" + database, "/postgres");
		try (Connection admin = DriverManager.getConnection(adminUrl, postgres.getUsername(), postgres.getPassword())) {
			admin.createStatement().execute("ALTER DATABASE \"" + database + "\" ALLOW_CONNECTIONS false");
			try {
				admin.createStatement().execute(
						"SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '" + database + "'");
				for (int i = 1; i <= 20; i++) {
					kafka.send(CommonConfig.RAW_TOPIC, ws + ":u" + i,
							new EventMessage(ws, newEvent("acme", "u" + i, "login", NOW)).toBytes()).get();
				}
				HttpResponse<String> response = post("pub_not_cached", batch("{}"));
				assertThat(response.statusCode()).isEqualTo(503);
				assertThat(response.headers().firstValue("Retry-After")).isPresent();
				// Longer than the 10 immediate attempts after which Spring Kafka would skip the messages by default.
				Thread.sleep(8000);
				// The key left the cache long ago, but nobody can revoke it during an outage.
				assertThat(post(key, batch(event(UUID.randomUUID(), NOW, "acme", "u21", "login"))).statusCode()).isEqualTo(202);
				// Unknown keys must not queue up, each one waiting for its turn to fail.
				long start = System.nanoTime();
				for (int i = 0; i < 10; i++) {
					assertThat(post("pub_unknown_" + i, batch("{}")).statusCode()).isEqualTo(503);
				}
				assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(4));
			}
			finally {
				admin.createStatement().execute("ALTER DATABASE \"" + database + "\" ALLOW_CONNECTIONS true");
			}
		}
		await(() -> {
			try {
				return events(ws) == 22;
			}
			catch (org.springframework.dao.DataAccessException e) {
				return false;
			}
		});
		assertThat(deadLetters()).isEqualTo(deadLettersBefore);
		// The API asks PostgreSQL again by itself.
		await(() -> post("pub_unknown", batch("{}")).statusCode() == 401);
	}

	private long deadLetters() {
		try (KafkaConsumer<String, byte[]> consumer = new KafkaConsumer<>(
				Map.of("bootstrap.servers", kafkaContainer.getBootstrapServers()), new StringDeserializer(),
				new ByteArrayDeserializer())) {
			var partition = new org.apache.kafka.common.TopicPartition(CommonConfig.DEAD_LETTER_TOPIC, 0);
			return consumer.endOffsets(List.of(partition)).get(partition);
		}
	}

	@Test
	void eventsOutOfOrderKeepTheEarliestFirstActivity() {
		UUID ws = workspace("order");
		Instant early = NOW.minus(Duration.ofDays(90));
		store.store(ws, List.of(newEvent("acme", "u1", "login", NOW)));
		store.store(ws, List.of(newEvent("acme", "u1", "login", early)));
		store.store(ws, List.of(newEvent("acme", "u1", "login", NOW.minus(Duration.ofDays(5)))));
		assertThat(jdbc.sql("""
				SELECT a.first_active_at = :early AND a.last_active_at = :now AND u.first_active_at = :early
				       AND f.first_used_at = :early
				FROM accounts a JOIN end_users u USING (workspace_id) JOIN feature_first_uses f USING (workspace_id)
				WHERE workspace_id = :ws""").param("early", java.sql.Timestamp.from(early))
				.param("now", java.sql.Timestamp.from(NOW)).param("ws", ws).query(Boolean.class).single()).isTrue();
	}

	@Test
	void concurrentWritersDoNotDeadlockAndTheRollupCanBeRebuilt() throws Exception {
		UUID ws = workspace("concurrent");
		Random random = new Random(1);
		ExecutorService threads = Executors.newFixedThreadPool(4);
		try {
			List<Future<Integer>> results = new ArrayList<>();
			for (int batch = 0; batch < 80; batch++) {
				List<Event> events = new ArrayList<>();
				for (int i = 0; i < 60; i++) {
					events.add(newEvent("a" + i % 6, "u" + i % 5, "f" + i % 4, NOW.minus(Duration.ofDays(random.nextInt(4)))));
				}
				Collections.shuffle(events, random);
				results.add(threads.submit(() -> store.store(ws, events)));
			}
			for (Future<Integer> result : results) {
				assertThat(result.get()).isEqualTo(60);
			}
		}
		finally {
			threads.shutdownNow();
		}
		List<String> incremental = rollup(ws);
		assertThat(count("SELECT sum(events) FROM daily_activity WHERE workspace_id = ?", ws)).isEqualTo(4800);
		jdbc.sql("SELECT rebuild_daily_activity(?)").param(ws).query(Long.class).single();
		assertThat(rollup(ws)).isEqualTo(incremental);
	}

	@Test
	void eventsWithoutAPartitionWaitInTheDefaultOne() {
		UUID ws = workspace("partitions");
		store.store(ws, List.of(newEvent("acme", "u1", "login", Instant.parse("2020-02-29T23:59:59Z"))));
		assertThat(count("SELECT count(*) FROM events_default WHERE workspace_id = ?", ws)).isEqualTo(1);
		String ensure = "SELECT ensure_event_partitions('2020-02-10', '2020-03-01')";
		assertThat(jdbc.sql(ensure).query(Integer.class).single()).isEqualTo(2);
		assertThat(jdbc.sql(ensure).query(Integer.class).single()).isZero();
		assertThat(count("SELECT count(*) FROM events_2020_02 WHERE workspace_id = ?", ws)).isEqualTo(1);
		assertThat(events(ws)).isEqualTo(1);
	}

	private static Event newEvent(String account, String user, String name, Instant at) {
		return new Event(UUID.randomUUID(), name, at, user, account, JsonMapper.shared().createObjectNode());
	}
}
