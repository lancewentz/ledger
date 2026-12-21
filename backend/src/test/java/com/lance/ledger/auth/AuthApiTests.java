package com.lance.ledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;
import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.business.MembershipRole;
import com.lance.ledger.business.TestBusinesses;

/** Login, the current user, password changes, and token validation (DESIGN.md §7.1, A7). */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class AuthApiTests {

	private static final String AUTH = "/api/v1/auth";
	private static final String PROBLEMS = "https://ledger.example/problems/";

	@Autowired
	WebApplicationContext context;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	JwtEncoder encoder;

	MockMvc mvc;
	long business;
	long userId;
	String email;

	@BeforeEach
	void userInABusiness() {
		mvc = TestAuth.anonymousMvc(context);
		business = TestBusinesses.create(jdbc);
		userId = TestAuth.createUser(jdbc, "Login.User", false);
		email = TestAuth.emailOf(jdbc, userId);
		TestBusinesses.addMember(jdbc, business, userId, MembershipRole.USER);
	}

	// --- login -------------------------------------------------------------------------------------------------------

	@Test
	void loginReturnsATokenTheUserAndTheirBusinesses() throws Exception {
		var token = login(email, TestAuth.PASSWORD)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.token").isString())
			.andExpect(jsonPath("$.expiresAt").isString())
			.andExpect(jsonPath("$.user.id").value(userId))
			.andExpect(jsonPath("$.user.email").value(email))
			.andExpect(jsonPath("$.user.systemAdmin").value(false))
			.andExpect(jsonPath("$.user.passwordHash").doesNotExist())
			.andExpect(jsonPath("$.businesses", hasSize(1)))
			.andExpect(jsonPath("$.businesses[0].id").value(business))
			.andExpect(jsonPath("$.businesses[0].status").value("ACTIVE"))
			.andExpect(jsonPath("$.businesses[0].role").value("USER"))
			.andReturn().getResponse().getContentAsString();

		mvc.perform(get(AUTH + "/me").with(TestAuth.bearer(JsonPath.read(token, "$.token"))))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.user.id").value(userId))
			.andExpect(jsonPath("$.businesses[0].id").value(business));
	}

	@Test
	void loginEmailIsCaseInsensitiveAndTrimmed() throws Exception {
		login("  " + email.toUpperCase() + " ", TestAuth.PASSWORD).andExpect(status().isOk());
	}

	@Test
	void aSuccessfulLoginRecordsItsTimeAndChangesNothingElse() throws Exception {
		login(email, "wrong-password").andExpect(status().isUnauthorized());
		assertThat(TestAuth.lastLoginAt(jdbc, email)).as("a failed login records nothing").isNull();
		var before = jdbc.queryForMap("SELECT updated_at, credentials_changed_at FROM app_user WHERE id = ?", userId);
		var start = Instant.now();

		var token = JsonPath.<String>read(login(email, TestAuth.PASSWORD).andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString(), "$.token");

		assertThat(TestAuth.lastLoginAt(jdbc, email)).isBetween(start.minusSeconds(1), Instant.now());
		assertThat(jdbc.queryForMap("SELECT updated_at, credentials_changed_at FROM app_user WHERE id = ?", userId))
			.as("recording the login leaves the row's other timestamps alone").isEqualTo(before);
		// The token issued with it still works: credentials_changed_at (A7) did not move.
		mvc.perform(get(AUTH + "/me").with(TestAuth.bearer(token))).andExpect(status().isOk());
	}

	@Test
	void everyLoginFailureIsTheSame401() throws Exception {
		var invited = TestAuth.uniqueEmail("invited");
		jdbc.update("INSERT INTO app_user (email, display_name, status) VALUES (?, 'Invited', 'INVITED')", invited);
		long deactivated = TestAuth.createUser(jdbc, "deactivated", false);
		jdbc.update("UPDATE app_user SET status = 'DEACTIVATED' WHERE id = ?", deactivated);

		String expected = null;
		for (var attempt : new String[][] { { email, "wrong-password" }, { TestAuth.uniqueEmail("nobody"), "x" },
				{ invited, TestAuth.PASSWORD }, { TestAuth.emailOf(jdbc, deactivated), TestAuth.PASSWORD } }) {
			var body = login(attempt[0], attempt[1])
				.andExpect(status().isUnauthorized())
				.andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
				.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-credentials"))
				.andReturn().getResponse().getContentAsString();
			if (expected == null) {
				expected = body;
			}
			assertThat(body).as("login failure for %s", attempt[0]).isEqualTo(expected);
		}
	}

	@Test
	void loginNeedsEmailAndPassword() throws Exception {
		mvc.perform(post(AUTH + "/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors", hasSize(2)));
	}

	// --- token validation (A7) ---------------------------------------------------------------------------------------

	@Test
	void missingTokenIs401ProblemDetail() throws Exception {
		mvc.perform(get(AUTH + "/me"))
			.andExpect(status().isUnauthorized())
			.andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
			.andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
			.andExpect(jsonPath("$.type").value(PROBLEMS + "unauthorized"))
			.andExpect(jsonPath("$.status").value(401));
	}

	@ParameterizedTest
	@ValueSource(strings = { "not-a-jwt", "eyJhbGciOiJIUzI1NiJ9.e30.c2lnbmF0dXJl" })
	void malformedTokenIs401(String token) throws Exception {
		mvc.perform(get(AUTH + "/me").with(TestAuth.bearer(token)))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "unauthorized"));
	}

	@Test
	void tokenSignedWithAnotherKeyIs401() throws Exception {
		var otherKey = new SecretKeySpec("another-secret-that-is-at-least-32-bytes".getBytes(), "HmacSHA256");
		var forged = NimbusJwtEncoder.withSecretKey(otherKey).algorithm(MacAlgorithm.HS256).build()
			.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims(Instant.now(),
					credentialsVersion())))
			.getTokenValue();

		mvc.perform(get(AUTH + "/me").with(TestAuth.bearer(forged))).andExpect(status().isUnauthorized());
	}

	@Test
	void expiredTokenIs401() throws Exception {
		var expired = sign(claims(Instant.now().minus(2, ChronoUnit.HOURS), credentialsVersion()));

		mvc.perform(get(AUTH + "/me").with(TestAuth.bearer(expired))).andExpect(status().isUnauthorized());
	}

	@Test
	void tokenWithoutCredentialsVersionIs401() throws Exception {
		var now = Instant.now();
		var token = sign(JwtClaimsSet.builder().subject(Long.toString(userId)).issuedAt(now)
			.expiresAt(now.plusSeconds(600)).build());

		mvc.perform(get(AUTH + "/me").with(TestAuth.bearer(token))).andExpect(status().isUnauthorized());
	}

	@Test
	void deactivatedUsersTokenStopsWorkingOnTheNextRequest() throws Exception {
		var token = TestAuth.token(context, userId);
		mvc.perform(get(AUTH + "/me").with(TestAuth.bearer(token))).andExpect(status().isOk());

		jdbc.update("UPDATE app_user SET status = 'DEACTIVATED' WHERE id = ?", userId);

		mvc.perform(get(AUTH + "/me").with(TestAuth.bearer(token))).andExpect(status().isUnauthorized());
		mvc.perform(get(TestBusinesses.path(business) + "/accounts").with(TestAuth.bearer(token)))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void deactivatedMembershipLosesTheBusinessButKeepsTheLogin() throws Exception {
		var token = TestAuth.token(context, userId);
		mvc.perform(get(TestBusinesses.path(business) + "/accounts").with(TestAuth.bearer(token)))
			.andExpect(status().isOk());

		jdbc.update("UPDATE business_membership SET active = FALSE WHERE business_id = ? AND user_id = ?", business,
				userId);

		mvc.perform(get(TestBusinesses.path(business) + "/accounts").with(TestAuth.bearer(token)))
			.andExpect(status().isNotFound());
		mvc.perform(get(AUTH + "/me").with(TestAuth.bearer(token)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.businesses", hasSize(0)));
	}

	// --- me / change password ----------------------------------------------------------------------------------------

	@Test
	void userCanRenameThemselves() throws Exception {
		var me = TestAuth.mvcAs(context, userId);
		me.perform(put(AUTH + "/me").contentType(MediaType.APPLICATION_JSON).content("{\"displayName\": \" Lee \"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.user.displayName").value("Lee"));
		me.perform(put(AUTH + "/me").contentType(MediaType.APPLICATION_JSON).content("{\"displayName\": \"\"}"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void changingThePasswordInvalidatesEarlierTokens() throws Exception {
		var oldToken = TestAuth.token(context, userId);

		var json = mvc.perform(post(AUTH + "/change-password").with(TestAuth.bearer(oldToken))
				.contentType(MediaType.APPLICATION_JSON)
				.content(passwords(TestAuth.PASSWORD, "a new passphrase")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.token").isString())
			.andExpect(jsonPath("$.expiresAt").isString())
			.andReturn().getResponse().getContentAsString();
		String newToken = JsonPath.read(json, "$.token");

		mvc.perform(get(AUTH + "/me").with(TestAuth.bearer(oldToken))).andExpect(status().isUnauthorized());
		mvc.perform(get(AUTH + "/me").with(TestAuth.bearer(newToken))).andExpect(status().isOk());
		login(email, TestAuth.PASSWORD).andExpect(status().isUnauthorized());
		login(email, "a new passphrase").andExpect(status().isOk());
	}

	@Test
	void changePasswordChecksTheCurrentPasswordAndTheRules() throws Exception {
		var me = TestAuth.mvcAs(context, userId);
		me.perform(post(AUTH + "/change-password").contentType(MediaType.APPLICATION_JSON)
				.content(passwords("wrong", "a new passphrase")))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "wrong-password"));
		me.perform(post(AUTH + "/change-password").contentType(MediaType.APPLICATION_JSON)
				.content(passwords(TestAuth.PASSWORD, "short")))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-password"));
		// 40 two-byte characters: 40 characters but 80 bytes, over BCrypt's 72-byte limit.
		me.perform(post(AUTH + "/change-password").contentType(MediaType.APPLICATION_JSON)
				.content(passwords(TestAuth.PASSWORD, "é".repeat(40))))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-password"));
		// Nothing changed.
		login(email, TestAuth.PASSWORD).andExpect(status().isOk());
	}

	// --- Google sign-in switched off (the default; GoogleSignInApiTests covers it on) ------------------------------------

	@Test
	void withGoogleNotConfiguredProvidersSayNoneAndEveryGoogleEndpointIs404() throws Exception {
		mvc.perform(get(AUTH + "/providers"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.google").isEmpty());

		var code = "{\"code\": \"c\", \"codeVerifier\": \"v\", \"nonce\": \"n\"";
		var token = TestAuth.token(context, userId);
		for (var call : new String[][] { { "/google/login", code + "}" },
				{ "/activate/google", code + ", \"token\": \"t\", \"displayName\": \"D\"}" },
				{ "/google/connect", code + ", \"currentPassword\": \"" + TestAuth.PASSWORD + "\"}" },
				{ "/google/disconnect", "{\"currentPassword\": \"" + TestAuth.PASSWORD + "\"}" } }) {
			mvc.perform(post(AUTH + call[0]).with(TestAuth.bearer(token)).contentType(MediaType.APPLICATION_JSON)
					.content(call[1]))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.type").value(PROBLEMS + "google-disabled"));
		}
	}

	@Test
	void meListsTheSignInMethods() throws Exception {
		TestAuth.mvcAs(context, userId).perform(get(AUTH + "/me"))
			.andExpect(jsonPath("$.user.hasPassword").value(true))
			.andExpect(jsonPath("$.user.googleConnected").value(false));
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	private ResultActions login(String email, String password) throws Exception {
		return mvc.perform(post(AUTH + "/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\": \"" + email + "\", \"password\": \"" + password + "\"}"));
	}

	private static String passwords(String current, String next) {
		return "{\"currentPassword\": \"" + current + "\", \"newPassword\": \"" + next + "\"}";
	}

	private long credentialsVersion() {
		return jdbc.queryForObject("SELECT credentials_changed_at FROM app_user WHERE id = ?", java.sql.Timestamp.class,
				userId).toInstant().toEpochMilli();
	}

	private JwtClaimsSet claims(Instant issuedAt, long credentialsVersion) {
		return JwtClaimsSet.builder()
			.subject(Long.toString(userId))
			.issuedAt(issuedAt)
			.expiresAt(issuedAt.plus(1, ChronoUnit.HOURS))
			.claim(TokenService.CREDENTIALS_CLAIM, credentialsVersion)
			.build();
	}

	private String sign(JwtClaimsSet claims) {
		return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
			.getTokenValue();
	}

}
