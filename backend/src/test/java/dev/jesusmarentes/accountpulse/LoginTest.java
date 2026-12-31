package dev.jesusmarentes.accountpulse;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class LoginTest extends IntegrationTest {

	@Test
	void eachMemberSeesOnlyTheirWorkspaces() throws Exception {
		UUID one = workspace("login-one");
		UUID two = workspace("login-two");
		workspace("login-three");
		member("ana@example.com", one, two);
		get("/api/overview", 401);
		assertThat(login(" Ana@Example.com ", "secret").statusCode()).isEqualTo(204);
		JsonNode me = get("/api/session", 200);
		assertThat(me.get("email").stringValue()).isEqualTo("ana@example.com");
		assertThat(me.get("workspaces").findValuesAsString("slug")).containsExactly("login-one", "login-two");
		assertThat(get("/api/overview", 200).get("workspace").stringValue()).isEqualTo("login-one");
		assertThat(get("/api/overview?workspace=login-two", 200).get("workspace").stringValue()).isEqualTo("login-two");
		for (String path : List.of("/api/overview?", "/api/accounts?", "/api/account?id=a&", "/api/retention?",
				"/api/trends?from=2027-06-01&to=2027-06-02&", "/api/funnel?step=a&step=b&from=2027-06-01&to=2027-06-02&")) {
			get(path + "workspace=login-three", 404);
			get(path + "workspace=unknown", 404);
		}
		jdbc.sql("DELETE FROM workspace_members WHERE workspace_id = ?").param(two).update();
		get("/api/overview?workspace=login-two", 404);

		assertThat(send("/api/logout", "").statusCode()).isEqualTo(204);
		get("/api/overview", 401);
	}

	@Test
	void cookiesAreProtectedAndEachLoginStartsANewSession() throws Exception {
		member("bea@example.com");
		HttpResponse<String> response = login("bea@example.com", "secret");
		String old = session;
		assertThat(response.headers().allValues("Set-Cookie")).isNotEmpty()
				.allSatisfy(cookie -> assertThat(cookie).contains("HttpOnly", "Secure", "SameSite=Lax"));
		login("bea@example.com", "secret");
		assertThat(session).isNotEqualTo(old);
		session = old;
		assertThat(get("/api/session", 200).get("email").isNull()).isTrue();
	}

	@Test
	void requestsWithoutACsrfTokenAreRefused() throws Exception {
		member("cleo@example.com", workspace("login-csrf"));
		login("cleo@example.com", "secret");
		for (String path : List.of("/api/login", "/api/demo", "/api/logout")) {
			assertThat(http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
					.header("Cookie", session).POST(HttpRequest.BodyPublishers.noBody()).build(),
					HttpResponse.BodyHandlers.ofString()).statusCode()).as(path).isEqualTo(403);
		}
		get("/api/overview", 200);
	}

	@Test
	void wrongPasswordsFailAndTooManyAttemptsHaveToWait() throws Exception {
		member("dan@example.com");
		assertThat(login("nobody@example.com", "secret").statusCode()).isEqualTo(401);
		int status = 0;
		for (int i = 0; i < 30 && status != 429; i++) {
			status = login("dan@example.com", "wrong").statusCode();
			assertThat(status).isIn(401, 429);
		}
		assertThat(status).isEqualTo(429);
		assertThat(session).isNull();
	}
}
