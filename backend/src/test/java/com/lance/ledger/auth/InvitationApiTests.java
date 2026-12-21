package com.lance.ledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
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
 * Invitations by email and account activation (DESIGN.md §5.4, §7.1, §7.5, §7.6; Phase 5c): invite → email →
 * activate → log in, plus resending and every way a link can be bad.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class InvitationApiTests {

	private static final String PROBLEMS = "https://ledger.example/problems/";

	@Autowired
	WebApplicationContext context;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	RecordingMailer mailer;

	long business;
	String members;
	MockMvc asAdmin;
	MockMvc anonymous;

	@BeforeEach
	void businessAdmin() {
		business = TestBusinesses.create(jdbc);
		members = TestBusinesses.path(business) + "/members";
		asAdmin = TestAuth.mvcAs(context, TestBusinesses.adminOf(jdbc, business));
		anonymous = TestAuth.anonymousMvc(context);
	}

	@Test
	void invitedMemberActivatesWithTheEmailedLinkAndIsLoggedIn() throws Exception {
		var email = TestAuth.uniqueEmail("invitee");
		invite(email).andExpect(status().isCreated());

		var mail = mailer.lastTo(email);
		assertThat(mail.subject()).isEqualTo("You're invited to Ledger");
		assertThat(mail.body()).contains(businessName(), "http://localhost:5173/activate?token=", "7 days");
		var token = RecordingMailer.tokenIn(mail);
		assertThat(TestAuth.lastLoginAt(jdbc, email)).isNull();

		var json = activate(token, " Ivy Invitee ", "a long passphrase")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.token").isString())
			.andExpect(jsonPath("$.user.email").value(email))
			.andExpect(jsonPath("$.user.displayName").value("Ivy Invitee"))
			.andExpect(jsonPath("$.businesses[0].id").value(business))
			.andExpect(jsonPath("$.businesses[0].role").value("USER"))
			.andReturn().getResponse().getContentAsString();
		// Accepting an invitation logs the user in, so it counts as a login (V12).
		assertThat(TestAuth.lastLoginAt(jdbc, email)).isNotNull();

		anonymous.perform(get(TestBusinesses.path(business) + "/accounts")
				.with(TestAuth.bearer(JsonPath.read(json, "$.token"))))
			.andExpect(status().isOk());
		login(email, "a long passphrase").andExpect(status().isOk());
		asAdmin.perform(get(members).param("q", email)).andExpect(jsonPath("$[0].userStatus").value("ACTIVE"));
	}

	@Test
	void checkingALinkShowsWhoItIsForWithoutUsingItUp() throws Exception {
		var email = TestAuth.uniqueEmail("check");
		var token = invitedToken(email);

		for (int i = 0; i < 2; i++) {
			check(token).andExpect(status().isOk())
				.andExpect(jsonPath("$.email").value(email))
				.andExpect(jsonPath("$.displayName").value("Invitee"));
		}
		activate(token, "Chosen Name", "a long passphrase").andExpect(status().isOk());

		expectInvalidToken(check(token));
	}

	@Test
	void checkingRejectsEveryBadLinkLikeActivationDoes() throws Exception {
		expectInvalidToken(check("no-such-token"));
		anonymous.perform(post("/api/v1/auth/activate/check").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isBadRequest());

		var expired = TestAuth.uniqueEmail("expired-check");
		var expiredToken = invitedToken(expired);
		jdbc.update("""
				UPDATE user_token SET expires_at = now() - interval '1 minute'
				 WHERE user_id = (SELECT id FROM app_user WHERE email = ?)""", expired);
		expectInvalidToken(check(expiredToken));

		var blocked = TestAuth.uniqueEmail("blocked-check");
		var blockedToken = invitedToken(blocked);
		jdbc.update("UPDATE app_user SET status = 'DEACTIVATED' WHERE email = ?", blocked);
		expectInvalidToken(check(blockedToken));
	}

	@Test
	void anActivationLinkWorksOnce() throws Exception {
		var token = invitedToken(TestAuth.uniqueEmail("once"));
		activate(token, "Once", "a long passphrase").andExpect(status().isOk());

		expectInvalidToken(activate(token, "Twice", "another passphrase"));
	}

	@Test
	void aRejectedPasswordDoesNotUseUpTheLink() throws Exception {
		var token = invitedToken(TestAuth.uniqueEmail("weak"));

		activate(token, "Weak", "short")
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-password"));
		activate(token, "Strong", "a long passphrase").andExpect(status().isOk());
	}

	@Test
	void anExpiredLinkIsRejected() throws Exception {
		var email = TestAuth.uniqueEmail("late");
		var token = invitedToken(email);
		jdbc.update("""
				UPDATE user_token SET expires_at = now() - interval '1 minute'
				 WHERE user_id = (SELECT id FROM app_user WHERE email = ?)""", email);

		expectInvalidToken(activate(token, "Late", "a long passphrase"));
	}

	@Test
	void unknownOrMalformedTokensAreRejected() throws Exception {
		expectInvalidToken(activate("no-such-token", "X", "a long passphrase"));
		anonymous.perform(post("/api/v1/auth/activate").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void onlyTheHashOfTheTokenIsStored() throws Exception {
		var email = TestAuth.uniqueEmail("hashed");
		var token = invitedToken(email);

		var stored = jdbc.queryForObject("""
				SELECT token_hash FROM user_token WHERE user_id = (SELECT id FROM app_user WHERE email = ?)""",
				String.class, email);
		assertThat(stored).hasSize(64).isNotEqualTo(token).isEqualTo(UserTokenService.hash(token));
	}

	@Test
	void resendingSendsANewLinkAndRetiresTheOldOne() throws Exception {
		var email = TestAuth.uniqueEmail("resend");
		var first = invitedToken(email);
		long userId = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", Long.class, email);

		asAdmin.perform(post(members + "/" + userId + "/resend-invitation"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.userStatus").value("INVITED"));
		var second = RecordingMailer.tokenIn(mailer.lastTo(email));

		assertThat(mailer.sentTo(email)).hasSize(2);
		assertThat(second).isNotEqualTo(first);
		expectInvalidToken(activate(first, "Old", "a long passphrase"));
		activate(second, "New", "a long passphrase").andExpect(status().isOk());

		// Activated now: nothing left to resend.
		asAdmin.perform(post(members + "/" + userId + "/resend-invitation"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "not-invited"));
	}

	@Test
	void onlyBusinessAdminsCanResend() throws Exception {
		long user = TestAuth.createUser(jdbc, "plain", false);
		TestBusinesses.addMember(jdbc, business, user, MembershipRole.USER);
		var email = TestAuth.uniqueEmail("pending");
		invitedToken(email);
		long invited = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", Long.class, email);

		TestAuth.mvcAs(context, user).perform(post(members + "/" + invited + "/resend-invitation"))
			.andExpect(status().isForbidden());
		asAdmin.perform(post(members + "/" + Long.MAX_VALUE + "/resend-invitation")).andExpect(status().isNotFound());
	}

	@Test
	void anExistingUserGetsANotificationWithoutALink() throws Exception {
		long existing = TestAuth.createUser(jdbc, "existing", false);
		var email = TestAuth.emailOf(jdbc, existing);

		invite(email).andExpect(status().isCreated());

		var mail = mailer.lastTo(email);
		assertThat(mail.subject()).isEqualTo("You now have access to " + businessName());
		assertThat(mail.body()).doesNotContain("token=");
	}

	@Test
	void aFailedInvitationSendsNothing() throws Exception {
		long member = TestAuth.createUser(jdbc, "member", false);
		TestBusinesses.addMember(jdbc, business, member, MembershipRole.USER);
		var email = TestAuth.emailOf(jdbc, member);

		invite(email).andExpect(status().isConflict());

		assertThat(mailer.sentTo(email)).isEmpty();
	}

	@Test
	void aDeactivatedInvitedUserCannotActivate() throws Exception {
		var email = TestAuth.uniqueEmail("blocked");
		var token = invitedToken(email);
		jdbc.update("UPDATE app_user SET status = 'DEACTIVATED' WHERE email = ?", email);

		expectInvalidToken(activate(token, "Blocked", "a long passphrase"));
	}

	@Test
	void onboardingEmailsTheFirstBusinessAdmin() throws Exception {
		var sysadmin = TestAuth.mvcAs(context, TestAuth.createUser(jdbc, "sysadmin", true));
		var email = TestAuth.uniqueEmail("founder");
		var created = sysadmin.perform(post("/api/v1/admin/businesses").contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\": \"Founded\", \"admin\": {\"email\": \"" + email + "\", \"displayName\": \"F\"}}"))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		long founded = ((Number) JsonPath.read(created, "$.id")).longValue();

		var json = activate(RecordingMailer.tokenIn(mailer.lastTo(email)), "Founder", "a long passphrase")
			.andExpect(jsonPath("$.businesses[0].role").value("BUSINESS_ADMIN"))
			.andReturn().getResponse().getContentAsString();
		anonymous.perform(get(TestBusinesses.path(founded) + "/members")
				.with(TestAuth.bearer(JsonPath.read(json, "$.token"))))
			.andExpect(status().isOk());

		// The system admin can also resend, through the admin endpoints (409: already activated).
		long founder = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", Long.class, email);
		sysadmin.perform(post("/api/v1/admin/businesses/" + founded + "/members/" + founder + "/resend-invitation"))
			.andExpect(status().isConflict());
	}

	@Test
	void invitedSystemAdminActivatesAndCanAdminister() throws Exception {
		var sysadmin = TestAuth.mvcAs(context, TestAuth.createUser(jdbc, "sysadmin", true));
		var email = TestAuth.uniqueEmail("newadmin");
		var created = sysadmin.perform(post("/api/v1/admin/system-admins").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"" + email + "\", \"displayName\": \"New\"}"))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		long id = ((Number) JsonPath.read(created, "$.id")).longValue();
		assertThat(mailer.lastTo(email).body()).contains("system administrator");

		// A lost link can be replaced by any system admin.
		sysadmin.perform(post("/api/v1/admin/users/" + id + "/resend-invitation")).andExpect(status().isOk());
		var json = activate(RecordingMailer.tokenIn(mailer.lastTo(email)), "New Admin", "a long passphrase")
			.andExpect(jsonPath("$.user.systemAdmin").value(true))
			.andReturn().getResponse().getContentAsString();

		anonymous.perform(get("/api/v1/admin/businesses").with(TestAuth.bearer(JsonPath.read(json, "$.token"))))
			.andExpect(status().isOk());
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	private ResultActions invite(String email) throws Exception {
		return asAdmin.perform(post(members).contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\": \"" + email + "\", \"displayName\": \"Invitee\", \"role\": \"USER\"}"));
	}

	/** Invites {@code email} as a new member and returns the token from the activation email. */
	private String invitedToken(String email) throws Exception {
		invite(email).andExpect(status().isCreated());
		return RecordingMailer.tokenIn(mailer.lastTo(email));
	}

	private ResultActions activate(String token, String displayName, String password) throws Exception {
		return anonymous.perform(post("/api/v1/auth/activate").contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\": \"" + token + "\", \"displayName\": \"" + displayName + "\", \"password\": \""
					+ password + "\"}"));
	}

	private ResultActions check(String token) throws Exception {
		return anonymous.perform(post("/api/v1/auth/activate/check").contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\": \"" + token + "\"}"));
	}

	private ResultActions login(String email, String password) throws Exception {
		return anonymous.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\": \"" + email + "\", \"password\": \"" + password + "\"}"));
	}

	private String businessName() {
		return jdbc.queryForObject("SELECT name FROM business WHERE id = ?", String.class, business);
	}

	private static void expectInvalidToken(ResultActions result) throws Exception {
		result.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-token"));
	}

}
