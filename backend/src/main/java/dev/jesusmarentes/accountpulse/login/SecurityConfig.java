package dev.jesusmarentes.accountpulse.login;

import dev.jesusmarentes.accountpulse.config.AppProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;

/** The dashboard's API needs a session. Events use API keys instead, and the page itself is public. */
@Configuration
@ConditionalOnWebApplication
class SecurityConfig {

	@Bean
	@Order(1)
	SecurityFilterChain dashboardApi(HttpSecurity http, CsrfTokenRepository csrfTokens,
			SecurityContextRepository sessions) throws Exception {
		return http.securityMatcher("/api/**")
				.authorizeHttpRequests(requests -> requests
						.requestMatchers("/api/session", "/api/login", "/api/demo").permitAll()
						.anyRequest().authenticated())
				.csrf(csrf -> csrf.csrfTokenRepository(csrfTokens))
				.securityContext(context -> context.securityContextRepository(sessions))
				.requestCache(AbstractHttpConfigurer::disable)
				.logout(logout -> logout.logoutUrl("/api/logout")
						.logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
				.exceptionHandling(errors -> errors
						.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
				.build();
	}

	/** Adds the usual security headers. The Cache-Control ones come from DashboardPages. */
	@Bean
	@Order(2)
	SecurityFilterChain everythingElse(HttpSecurity http) throws Exception {
		return http.authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
				.csrf(AbstractHttpConfigurer::disable)
				.logout(AbstractHttpConfigurer::disable)
				.requestCache(AbstractHttpConfigurer::disable)
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.headers(headers -> headers.cacheControl(cache -> cache.disable()))
				.build();
	}

	/** The page gets the token from /api/session, so no script needs to read the cookie. */
	@Bean
	CsrfTokenRepository csrfTokens(AppProperties properties) {
		CookieCsrfTokenRepository tokens = new CookieCsrfTokenRepository();
		tokens.setCookieCustomizer(cookie -> cookie.httpOnly(true).secure(properties.secureCookies()).sameSite("Lax"));
		return tokens;
	}

	@Bean
	SecurityContextRepository sessions() {
		return new HttpSessionSecurityContextRepository();
	}

	@Bean
	AuthenticationManager passwords(JdbcClient jdbc) {
		DaoAuthenticationProvider provider = new DaoAuthenticationProvider(email -> jdbc
				.sql("SELECT password_hash FROM members WHERE email = ?").param(email).query(String.class).optional()
				.map(hash -> User.withUsername(email).password(hash).build())
				.orElseThrow(() -> new UsernameNotFoundException("Unknown member")));
		provider.setPasswordEncoder(new BCryptPasswordEncoder());
		return new ProviderManager(provider);
	}
}
