package dev.jesusmarentes.accountpulse;

import static org.assertj.core.api.Assertions.assertThat;

import dev.jesusmarentes.accountpulse.ingest.ApiKey;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Runs the API and the worker against real PostgreSQL and Kafka. Each test uses its own workspace. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
		"accountpulse.key-cache-ttl=1s", "accountpulse.demo-member=demo@example.com", "accountpulse.retry-initial=100ms", "accountpulse.retry-max=500ms",
		"spring.datasource.hikari.connection-timeout=1000", "logging.level.org.apache.kafka=ERROR"})
@ActiveProfiles({"api", "worker"})
@Import(IntegrationTest.Containers.class)
abstract class IntegrationTest {

	static final Instant NOW = Instant.parse("2027-06-15T12:00:00Z");

	@TestConfiguration(proxyBeanMethods = false)
	static class Containers {
		@Bean
		@ServiceConnection
		PostgreSQLContainer postgres() {
			return new PostgreSQLContainer("postgres:18.7-alpine3.24");
		}

		@Bean
		@ServiceConnection
		KafkaContainer kafka() {
			return new KafkaContainer("apache/kafka-native:4.4.0");
		}

		@Bean
		@ServiceConnection(name = "redis")
		GenericContainer<?> redis() {
			return new GenericContainer<>("redis:8.12.2-alpine3.23").withExposedPorts(6379);
		}

		@Bean
		@Primary
		Clock fixedClock() {
			return Clock.fixed(NOW, ZoneOffset.UTC);
		}
	}

	/** Connects as the owner, to see every workspace. The application's own connections cannot. */
	JdbcClient jdbc;
	@LocalServerPort
	int port;
	final HttpClient http = HttpClient.newHttpClient();
	/** Cookie of the signed in Member, or null. */
	String session;

	@Autowired
	void connectAsOwner(PostgreSQLContainer container) {
		jdbc = JdbcClient.create(new DriverManagerDataSource(container.getJdbcUrl(), container.getUsername(),
				container.getPassword()));
	}

	UUID workspace(String slug) {
		return jdbc.sql("INSERT INTO workspaces (slug, name) VALUES (?, ?) RETURNING id").param(slug).param(slug)
				.query(UUID.class).single();
	}

	/** Their password is "secret". */
	void member(String email, UUID... workspaces) {
		jdbc.sql("INSERT INTO members (email, password_hash) VALUES (?, ?)").param(email)
				.param(new BCryptPasswordEncoder(4).encode("secret")).update();
		for (UUID workspace : workspaces) {
			jdbc.sql("INSERT INTO workspace_members SELECT ?, id FROM members WHERE email = ?").param(workspace)
					.param(email).update();
		}
	}

	/** Sends the CSRF token and the session, as the page does, and keeps the new session if there is one. */
	HttpResponse<String> send(String path, String body) throws IOException, InterruptedException {
		String base = "http://localhost:" + port;
		HttpRequest.Builder first = HttpRequest.newBuilder(URI.create(base + "/api/session"));
		if (session != null) {
			first.header("Cookie", session);
		}
		HttpResponse<String> before = http.send(first.build(), HttpResponse.BodyHandlers.ofString());
		String csrf = before.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
		HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(base + path))
				.header("Cookie", session == null ? csrf : csrf + "; " + session).header("Content-Type", "application/json")
				.header("X-XSRF-TOKEN", JsonMapper.shared().readTree(before.body()).get("csrfToken").stringValue())
				.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
		response.headers().allValues("Set-Cookie").stream().filter(cookie -> cookie.startsWith("JSESSIONID="))
				.forEach(cookie -> session = cookie.split(";")[0]);
		return response;
	}

	HttpResponse<String> login(String email, String password) throws IOException, InterruptedException {
		return send("/api/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password));
	}

	String key(UUID workspace, String permission, String... origins) {
		String key = ApiKey.generate(permission.equals("import"));
		jdbc.sql("""
				INSERT INTO api_keys (workspace_id, prefix, key_hash, permission, allowed_origins)
				VALUES (?, ?, ?, ?, ?::text[])""").param(workspace).param(key.substring(0, ApiKey.PREFIX_LENGTH))
				.param(ApiKey.hash(key)).param(permission).param("{" + String.join(",", origins) + "}").update();
		return key;
	}

	static String event(UUID id, Instant at, String account, String user, String name) {
		return """
				{"event_id":"%s","occurred_at":"%s","account_id":"%s","user_id":"%s","name":"%s","properties":{"n":1}}"""
				.formatted(id, at, account, user, name);
	}

	static String batch(List<String> events) {
		return "{\"events\":[" + String.join(",", events) + "]}";
	}

	static String batch(String... events) {
		return batch(List.of(events));
	}

	HttpResponse<String> post(String key, String body, String... headers) throws IOException, InterruptedException {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/events"))
				.header("Authorization", "Bearer " + key).header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(body));
		if (headers.length > 0) {
			request.headers(headers);
		}
		return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	JsonNode get(String path, int status) throws IOException, InterruptedException {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
		if (session != null) {
			request.header("Cookie", session);
		}
		HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		return JsonMapper.shared().readTree(response.body());
	}

	long events(UUID workspace) {
		return count("SELECT count(*) FROM events WHERE workspace_id = ?", workspace);
	}

	long count(String sql, UUID workspace) {
		return jdbc.sql(sql).param(workspace).query(Long.class).single();
	}

	List<String> rollup(UUID workspace) {
		return new ArrayList<>(jdbc.sql("""
				SELECT concat_ws('|', day, account_id, user_id, event_name, events) FROM daily_activity
				WHERE workspace_id = ? ORDER BY 1""").param(workspace).query(String.class).list());
	}

	static void await(Callable<Boolean> condition) throws Exception {
		Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
		while (!condition.call()) {
			if (Instant.now().isAfter(deadline)) {
				throw new AssertionError("The condition was not met in 30 seconds");
			}
			Thread.sleep(50);
		}
	}
}
