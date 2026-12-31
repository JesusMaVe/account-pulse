package dev.jesusmarentes.accountpulse.login;

import dev.jesusmarentes.accountpulse.config.AppProperties;
import dev.jesusmarentes.accountpulse.config.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Signing in to the dashboard. Signing out is /api/logout, in {@link SecurityConfig}. */
@RestController
@Profile("api")
@RequestMapping("/api")
class SessionController {

	private final AuthenticationManager passwords;
	private final SecurityContextRepository sessions;
	private final CsrfTokenRepository csrfTokens;
	private final RateLimiter limiter;
	private final JdbcClient jdbc;
	private final AppProperties properties;

	SessionController(AuthenticationManager passwords, SecurityContextRepository sessions, CsrfTokenRepository csrfTokens,
			RateLimiter limiter, JdbcClient jdbc, AppProperties properties) {
		this.passwords = passwords;
		this.sessions = sessions;
		this.csrfTokens = csrfTokens;
		this.limiter = limiter;
		this.jdbc = jdbc;
		this.properties = properties;
	}

	record WorkspaceName(String slug, String name) {
	}

	/** The email is null for someone who has not signed in. */
	record Session(String email, boolean demo, List<WorkspaceName> workspaces, String csrfToken) {
	}

	record Credentials(String email, String password) {
	}

	@GetMapping("/session")
	Session session(Authentication member, CsrfToken token) {
		List<WorkspaceName> workspaces = member == null ? List.of() : jdbc.sql("""
				SELECT w.slug, w.name FROM workspaces w JOIN workspace_members wm ON wm.workspace_id = w.id
				JOIN members m ON m.id = wm.member_id WHERE m.email = ? ORDER BY w.name, w.slug""")
				.param(member.getName()).query(WorkspaceName.class).list();
		return new Session(member == null ? null : member.getName(), !properties.demoMember().isBlank(), workspaces,
				token.getToken());
	}

	@PostMapping("/login")
	ResponseEntity<Void> login(@RequestBody Credentials credentials, HttpServletRequest request,
			HttpServletResponse response) {
		if (credentials.email() == null || credentials.password() == null) {
			return ResponseEntity.badRequest().build();
		}
		String email = credentials.email().strip().toLowerCase(Locale.ROOT);
		Duration wait = limiter.check("login:" + email, properties.loginLimit());
		if (!wait.isZero()) {
			return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
					.header(HttpHeaders.RETRY_AFTER, String.valueOf(wait.plusMillis(999).toSeconds())).build();
		}
		try {
			start(passwords.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(email, credentials.password())),
					request, response);
			return ResponseEntity.noContent().build();
		}
		catch (AuthenticationServiceException e) {
			// The database failed, which says nothing about the password.
			return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
		}
		catch (AuthenticationException e) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
		}
	}

	/** Signs in as the demo Member, who can only see what bin/admin gave them. */
	@PostMapping("/demo")
	ResponseEntity<Void> demo(HttpServletRequest request, HttpServletResponse response) {
		if (properties.demoMember().isBlank()) {
			return ResponseEntity.notFound().build();
		}
		start(UsernamePasswordAuthenticationToken.authenticated(properties.demoMember(), null, List.of()), request, response);
		return ResponseEntity.noContent().build();
	}

	/** Always in a new session, so that an ID planted in the browser before signing in is useless. */
	private void start(Authentication member, HttpServletRequest request, HttpServletResponse response) {
		HttpSession old = request.getSession(false);
		if (old != null) {
			old.invalidate();
		}
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(member);
		SecurityContextHolder.setContext(context);
		sessions.saveContext(context, request, response);
		csrfTokens.saveToken(null, request, response);
	}
}
