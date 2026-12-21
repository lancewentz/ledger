package com.lance.ledger.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.servlet.Filter;

import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * The authenticated test helper (DESIGN.md §10, Phase 5b): creates users, issues real tokens through
 * {@link TokenService}, and builds a {@link MockMvc} that sends one on every request through the real security filter
 * chain.
 */
public final class TestAuth {

	/** Password of every user created by {@link #createUser}. */
	public static final String PASSWORD = "password123";

	/** Low BCrypt cost keeps tests fast; the application verifies any cost. */
	private static final String PASSWORD_HASH = new BCryptPasswordEncoder(4).encode(PASSWORD);

	private TestAuth() {
	}

	/** A new ACTIVE user with {@link #PASSWORD} and a unique email starting with {@code prefix}. */
	public static long createUser(JdbcTemplate jdbc, String prefix, boolean systemAdmin) {
		return jdbc.queryForObject("""
				INSERT INTO app_user (email, password_hash, display_name, status, system_admin)
				VALUES (?, ?, ?, 'ACTIVE', ?) RETURNING id""", Long.class, Emails.normalize(uniqueEmail(prefix)), PASSWORD_HASH,
				"Test " + prefix, systemAdmin);
	}

	public static String uniqueEmail(String prefix) {
		return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@test.local";
	}

	public static String emailOf(JdbcTemplate jdbc, long userId) {
		return jdbc.queryForObject("SELECT email FROM app_user WHERE id = ?", String.class, userId);
	}

	/** The stored {@code last_login_at} (V12) of the user with this (lower-case) email, or null. */
	public static Instant lastLoginAt(JdbcTemplate jdbc, String email) {
		var at = jdbc.queryForObject("SELECT last_login_at FROM app_user WHERE email = ?", OffsetDateTime.class, email);
		return at == null ? null : at.toInstant();
	}

	/** A real token for the user, as {@code POST /auth/login} would issue. */
	public static String token(WebApplicationContext context, long userId) {
		var user = context.getBean(AppUserRepository.class).findById(userId).orElseThrow();
		return context.getBean(TokenService.class).issue(user).token();
	}

	/** Adds {@code Authorization: Bearer <token>} to one request (overrides a {@link #mvcAs} default). */
	public static RequestPostProcessor bearer(String token) {
		return request -> {
			request.removeHeader(HttpHeaders.AUTHORIZATION);
			request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
			return request;
		};
	}

	/** MockMvc through the security filter chain, sending no token unless a request adds one. */
	public static MockMvc anonymousMvc(WebApplicationContext context) {
		return MockMvcBuilders.webAppContextSetup(context)
			.addFilters(context.getBean("springSecurityFilterChain", Filter.class))
			.build();
	}

	/** MockMvc through the security filter chain that sends {@code userId}'s token on every request. */
	public static MockMvc mvcAs(WebApplicationContext context, long userId) {
		return MockMvcBuilders.webAppContextSetup(context)
			.addFilters(context.getBean("springSecurityFilterChain", Filter.class))
			.defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION, "Bearer " + token(context, userId)))
			.build();
	}

	/**
	 * Authenticates {@code userId} on this thread, for calling services directly (outside MockMvc). Pair with
	 * {@link #clear()}. A MockMvc request through the security filters clears it again when it finishes.
	 */
	public static void authenticate(long userId, boolean systemAdmin) {
		var authorities = systemAdmin ? List.of(new SimpleGrantedAuthority(UserJwtAuthenticationConverter.SYSTEM_ADMIN))
				: List.<SimpleGrantedAuthority>of();
		var context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(
				new AuthenticatedUser.Token(new AuthenticatedUser(userId, "test@test.local", systemAdmin), null,
						authorities));
		SecurityContextHolder.setContext(context);
	}

	public static void clear() {
		SecurityContextHolder.clearContext();
	}

}
