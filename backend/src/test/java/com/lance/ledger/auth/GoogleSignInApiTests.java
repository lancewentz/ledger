package com.lance.ledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;
import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.business.MembershipRole;
import com.lance.ledger.business.TestBusinesses;

/**
 * Sign in with Google (DESIGN.md §5.4, §7.1, A8–A11) with the fake Google client. Google sign-in is configured for
 * this context only; {@code AuthApiTests} covers it switched off.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = { "ledger.google.client-id=test-client.apps.googleusercontent.com",
		"ledger.google.client-secret=test-secret" })
class GoogleSignInApiTests {

	private static final String AUTH = "/api/v1/auth";
	private static final String PROBLEMS = "https://ledger.example/problems/";

	@Autowired
	WebApplicationContext context;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	JdbcConnectionDetails db;

	@Autowired
	FakeGoogleIdentityClient google;

	@Autowired
	RecordingMailer mailer;

	MockMvc anonymous;
	long business;
	long userId;
	String email;

	@BeforeEach
	void userInABusiness() {
		anonymous = TestAuth.anonymousMvc(context);
		business = TestBusinesses.create(jdbc);
		userId = TestAuth.createUser(jdbc, "google.user", false);
		email = TestAuth.emailOf(jdbc, userId);
		TestBusinesses.addMember(jdbc, business, userId, MembershipRole.USER);
	}

	// --- providers ---------------------------------------------------------------------------------------------------

	@Test
	void providersDescribeGoogleWithTheConfiguredRedirectUri() throws Exception {
		anonymous.perform(get(AUTH + "/providers"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.google.clientId").value("test-client.apps.googleusercontent.com"))
			.andExpect(jsonPath("$.google.authorizationUri").value("https://accounts.google.com/o/oauth2/v2/auth"))
			.andExpect(jsonPath("$.google.redirectUri").value("http://localhost:5173/auth/google/callback"))
			.andExpect(jsonPath("$.google.clientSecret").doesNotExist());
	}

	// --- login -------------------------------------------------------------------------------------------------------

	@Test
	void linkedUserSignsInWithGoogle() throws Exception {
		var subject = link(userId);
		assertThat(TestAuth.lastLoginAt(jdbc, email)).isNull();

		var json = googleLogin(google.codeFor(subject))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.user.id").value(userId))
			.andExpect(jsonPath("$.user.hasPassword").value(true))
			.andExpect(jsonPath("$.user.googleConnected").value(true))
			.andExpect(jsonPath("$.businesses[0].id").value(business))
			.andReturn().getResponse().getContentAsString();
		assertThat(TestAuth.lastLoginAt(jdbc, email)).isNotNull();

		anonymous.perform(get(AUTH + "/me").with(TestAuth.bearer(JsonPath.read(json, "$.token"))))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.user.id").value(userId));
	}

	@Test
	void unlinkedGoogleAccountIsNotLinkedEvenWhenItsEmailMatches() throws Exception {
		// The fake's email is <subject>@gmail.test; give the user that email: matching is never by email.
		var subject = FakeGoogleIdentityClient.newSubject();
		jdbc.update("UPDATE app_user SET email = ? WHERE id = ?", subject + "@gmail.test", userId);

		googleLogin(google.codeFor(subject))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "google-not-linked"));
	}

	@Test
	void failedGoogleExchangeIs401() throws Exception {
		googleLogin("not-a-code-google-issued")
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "google-sign-in-failed"));
	}

	@Test
	void aCodeWorksOnlyOnce() throws Exception {
		var code = google.codeFor(link(userId));
		googleLogin(code).andExpect(status().isOk());
		googleLogin(code).andExpect(status().isUnauthorized());
	}

	@Test
	void linkedUserWhoIsNotActiveCannotSignIn() throws Exception {
		var subject = link(userId);
		jdbc.update("UPDATE app_user SET status = 'DEACTIVATED' WHERE id = ?", userId);

		googleLogin(google.codeFor(subject))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-credentials"));
	}

	@Test
	void googleLoginNeedsCodeVerifierAndNonce() throws Exception {
		anonymous.perform(post(AUTH + "/google/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors.length()").value(3));
	}

	// --- activation with Google --------------------------------------------------------------------------------------

	@Test
	void invitedUserAcceptsWithGoogleAndHasNoPassword() throws Exception {
		var invitee = TestAuth.uniqueEmail("g.invitee");
		var token = invite(invitee);
		var code = google.codeForNewAccount();
		var subject = google.subjectOf(code);

		var json = activateWithGoogle(token, " Gail Google ", code)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.token").isString())
			.andExpect(jsonPath("$.user.email").value(Emails.normalize(invitee)))
			.andExpect(jsonPath("$.user.displayName").value("Gail Google"))
			.andExpect(jsonPath("$.user.hasPassword").value(false))
			.andExpect(jsonPath("$.user.googleConnected").value(true))
			.andExpect(jsonPath("$.businesses[0].id").value(business))
			.andReturn().getResponse().getContentAsString();

		assertThat(jdbc.queryForObject("SELECT status FROM app_user WHERE email = ?", String.class,
				Emails.normalize(invitee))).isEqualTo("ACTIVE");
		assertThat(TestAuth.lastLoginAt(jdbc, Emails.normalize(invitee))).isNotNull();
		googleLogin(google.codeFor(subject)).andExpect(status().isOk());
		// The invitation is used up.
		activateWithGoogle(token, "Again", google.codeForNewAccount())
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-token"));

		// No password: change-password points to "Forgot password", disconnecting would lock them out.
		var asInvitee = TestAuth.bearer(JsonPath.read(json, "$.token"));
		anonymous.perform(post(AUTH + "/change-password").with(asInvitee).contentType(MediaType.APPLICATION_JSON)
				.content("{\"currentPassword\": \"x\", \"newPassword\": \"a new passphrase\"}"))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "no-password"));
		disconnect(asInvitee, "anything")
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "last-sign-in-method"));
	}

	@Test
	void googleOnlyUserSetsAFirstPasswordThroughForgotPassword() throws Exception {
		var invitee = TestAuth.uniqueEmail("g.reset");
		activateWithGoogle(invite(invitee), "Gus", google.codeForNewAccount()).andExpect(status().isOk());

		anonymous.perform(post(AUTH + "/forgot-password").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"" + invitee + "\"}"))
			.andExpect(status().isAccepted());
		var resetToken = RecordingMailer.tokenIn(mailer.lastTo(invitee));
		anonymous.perform(post(AUTH + "/reset-password").contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\": \"" + resetToken + "\", \"password\": \"a first passphrase\"}"))
			.andExpect(status().isNoContent());

		anonymous.perform(post(AUTH + "/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"" + invitee + "\", \"password\": \"a first passphrase\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.user.hasPassword").value(true))
			.andExpect(jsonPath("$.user.googleConnected").value(true));
	}

	@Test
	void failedGoogleStepDoesNotUseUpTheInvitation() throws Exception {
		var invitee = TestAuth.uniqueEmail("g.retry");
		var token = invite(invitee);

		activateWithGoogle(token, "Retry", "bad-code").andExpect(status().isUnauthorized());

		activateWithGoogle(token, "Retry", google.codeForNewAccount()).andExpect(status().isOk());
	}

	@Test
	void activationWithAGoogleAccountLinkedElsewhereIs409AndKeepsTheInvitation() throws Exception {
		var subject = link(userId);
		var invitee = TestAuth.uniqueEmail("g.taken");
		var token = invite(invitee);

		activateWithGoogle(token, "Taken", google.codeFor(subject))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "google-already-linked"));

		activateWithGoogle(token, "Taken", google.codeForNewAccount()).andExpect(status().isOk());
	}

	@Test
	void activationWithGoogleChecksTheInvitationBeforeAskingGoogle() throws Exception {
		var code = google.codeForNewAccount();
		activateWithGoogle("no-such-invitation", "Nobody", code)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-token"));
		// The code was not spent on a bad invitation.
		assertThat(google.subjectOf(code)).isNotNull();
	}

	// --- connect / disconnect ----------------------------------------------------------------------------------------

	@Test
	void userConnectsGoogleWithTheirPasswordAndThenSignsInWithIt() throws Exception {
		var me = TestAuth.mvcAs(context, userId);
		var code = google.codeForNewAccount();
		var subject = google.subjectOf(code);

		connect(me, code, "wrong password")
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "wrong-password"));
		// The code was not used up by the wrong password, so the page can ask again.
		connect(me, code, TestAuth.PASSWORD)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.user.googleConnected").value(true))
			.andExpect(jsonPath("$.businesses[0].id").value(business));

		googleLogin(google.codeFor(subject)).andExpect(status().isOk())
			.andExpect(jsonPath("$.user.id").value(userId));
		connect(me, google.codeForNewAccount(), TestAuth.PASSWORD)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "google-already-linked"));
	}

	@Test
	void aGoogleAccountConnectsToOneUserOnly() throws Exception {
		var subject = link(userId);
		long other = TestAuth.createUser(jdbc, "other.google", false);

		connect(TestAuth.mvcAs(context, other), google.codeFor(subject), TestAuth.PASSWORD)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "google-already-linked"));
	}

	@Test
	void connectNeedsAToken() throws Exception {
		connect(anonymous, google.codeForNewAccount(), TestAuth.PASSWORD).andExpect(status().isUnauthorized());
	}

	@Test
	void disconnectingInvalidatesEarlierTokensAndEndsGoogleSignIn() throws Exception {
		var subject = link(userId);
		var oldToken = TestAuth.token(context, userId);

		disconnect(TestAuth.bearer(oldToken), "wrong password")
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "wrong-password"));
		var json = disconnect(TestAuth.bearer(oldToken), TestAuth.PASSWORD)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.token").isString())
			.andReturn().getResponse().getContentAsString();

		anonymous.perform(get(AUTH + "/me").with(TestAuth.bearer(oldToken))).andExpect(status().isUnauthorized());
		anonymous.perform(get(AUTH + "/me").with(TestAuth.bearer(JsonPath.read(json, "$.token"))))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.user.googleConnected").value(false));
		googleLogin(google.codeFor(subject))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "google-not-linked"));
	}

	@Test
	void disconnectingWhenNotConnectedIsHarmless() throws Exception {
		disconnect(TestAuth.bearer(TestAuth.token(context, userId)), TestAuth.PASSWORD).andExpect(status().isOk());
	}

	// --- admin -------------------------------------------------------------------------------------------------------

	@Test
	void reactivatingAGoogleOnlyUserMakesThemActiveAndTheAdminListShowsGoogle() throws Exception {
		var invitee = TestAuth.uniqueEmail("g.reactivate");
		activateWithGoogle(invite(invitee), "Rae", google.codeForNewAccount()).andExpect(status().isOk());
		long id = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", Long.class,
				Emails.normalize(invitee));
		var admin = TestAuth.mvcAs(context, TestAuth.createUser(jdbc, "g.sysadmin", true));

		admin.perform(post("/api/v1/admin/users/" + id + "/deactivate")).andExpect(status().isOk());
		admin.perform(post("/api/v1/admin/users/" + id + "/activate"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("ACTIVE"))
			.andExpect(jsonPath("$.googleConnected").value(true));
		admin.perform(get("/api/v1/admin/users").param("q", invitee))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.content[0].googleConnected").value(true));
	}

	// --- database (V11) ----------------------------------------------------------------------------------------------

	@Test
	void databaseRequiresAWayToSignInAndUniqueGoogleAccounts() {
		var subject = link(userId);
		long other = TestAuth.createUser(jdbc, "g.db", false);

		TestBusinesses.asOwner(db, owner -> {
			// A8: an ACTIVE user with neither a password nor Google.
			assertThatThrownBy(() -> owner.update("UPDATE app_user SET password_hash = NULL WHERE id = ?", other))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("app_user_active_can_sign_in");
			// A Google link alone is enough.
			owner.update("UPDATE app_user SET password_hash = NULL, google_subject = ? WHERE id = ?",
					FakeGoogleIdentityClient.newSubject(), other);
			// A9: one Google account, one user.
			assertThatThrownBy(() -> owner.update("UPDATE app_user SET google_subject = ? WHERE id = ?", subject, other))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("app_user_google_subject_key");
			return null;
		});
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	/** Links a new Google account to {@code user} directly in the database and returns its subject. */
	private String link(long user) {
		var subject = FakeGoogleIdentityClient.newSubject();
		jdbc.update("UPDATE app_user SET google_subject = ? WHERE id = ?", subject, user);
		return subject;
	}

	/** Invites {@code invitee} to the business as a new user and returns the token from the activation email. */
	private String invite(String invitee) throws Exception {
		TestAuth.mvcAs(context, TestBusinesses.adminOf(jdbc, business))
			.perform(post(TestBusinesses.path(business) + "/members").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"" + invitee + "\", \"displayName\": \"Invitee\", \"role\": \"USER\"}"))
			.andExpect(status().isCreated());
		return RecordingMailer.tokenIn(mailer.lastTo(invitee));
	}

	private ResultActions googleLogin(String code) throws Exception {
		return anonymous.perform(post(AUTH + "/google/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\": \"" + code + "\", \"codeVerifier\": \"verifier\", \"nonce\": \"nonce\"}"));
	}

	private ResultActions activateWithGoogle(String token, String displayName, String code) throws Exception {
		return anonymous.perform(post(AUTH + "/activate/google").contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\": \"" + token + "\", \"displayName\": \"" + displayName + "\", \"code\": \"" + code
					+ "\", \"codeVerifier\": \"verifier\", \"nonce\": \"nonce\"}"));
	}

	private static ResultActions connect(MockMvc mvc, String code, String password) throws Exception {
		return mvc.perform(post(AUTH + "/google/connect").contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\": \"" + code + "\", \"codeVerifier\": \"verifier\", \"nonce\": \"nonce\", "
					+ "\"currentPassword\": \"" + password + "\"}"));
	}

	private ResultActions disconnect(org.springframework.test.web.servlet.request.RequestPostProcessor as,
			String password) throws Exception {
		return anonymous.perform(post(AUTH + "/google/disconnect").with(as).contentType(MediaType.APPLICATION_JSON)
			.content("{\"currentPassword\": \"" + password + "\"}"));
	}

}
