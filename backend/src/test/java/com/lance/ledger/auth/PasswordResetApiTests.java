package com.lance.ledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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

import com.lance.ledger.TestcontainersConfiguration;

/** Forgot password and reset by email (DESIGN.md §5.4, §7.1; Phase 5c). */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class PasswordResetApiTests {

	private static final String PROBLEMS = "https://ledger.example/problems/";

	@Autowired
	WebApplicationContext context;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	RecordingMailer mailer;

	MockMvc mvc;
	long userId;
	String email;

	@BeforeEach
	void activeUser() {
		mvc = TestAuth.anonymousMvc(context);
		userId = TestAuth.createUser(jdbc, "forgetful", false);
		email = TestAuth.emailOf(jdbc, userId);
	}

	@Test
	void forgotThenResetThenLogIn() throws Exception {
		var oldLogin = TestAuth.token(context, userId);

		forgot(" " + email.toUpperCase() + " ").andExpect(status().isAccepted()).andExpect(content().string(""));
		var mail = mailer.lastTo(email);
		assertThat(mail.subject()).isEqualTo("Reset your Ledger password");
		assertThat(mail.body()).contains("http://localhost:5173/reset-password?token=", "60 minutes");

		reset(RecordingMailer.tokenIn(mail), "a brand new passphrase").andExpect(status().isNoContent());

		mvc.perform(get("/api/v1/auth/me").with(TestAuth.bearer(oldLogin))).andExpect(status().isUnauthorized());
		login(TestAuth.PASSWORD).andExpect(status().isUnauthorized());
		login("a brand new passphrase").andExpect(status().isOk());
	}

	/** The response never reveals whether an account exists, or whether it can log in. */
	@Test
	void forgotAnswersTheSameForEveryEmailAndOnlyMailsActiveUsers() throws Exception {
		var unknown = TestAuth.uniqueEmail("nobody");
		var invited = TestAuth.uniqueEmail("invited");
		jdbc.update("INSERT INTO app_user (email, display_name, status) VALUES (?, 'Invited', 'INVITED')", invited);
		long deactivated = TestAuth.createUser(jdbc, "deactivated", false);
		jdbc.update("UPDATE app_user SET status = 'DEACTIVATED' WHERE id = ?", deactivated);
		var deactivatedEmail = TestAuth.emailOf(jdbc, deactivated);

		for (var address : new String[] { email, unknown, invited, deactivatedEmail }) {
			forgot(address).andExpect(status().isAccepted()).andExpect(content().string(""));
		}

		assertThat(mailer.sentTo(email)).hasSize(1);
		assertThat(mailer.sentTo(unknown)).isEmpty();
		assertThat(mailer.sentTo(invited)).isEmpty();
		assertThat(mailer.sentTo(deactivatedEmail)).isEmpty();
	}

	@Test
	void checkingAResetLinkDoesNotUseItUp() throws Exception {
		var token = resetToken();
		check(token).andExpect(status().isOk()).andExpect(jsonPath("$.email").value(email));
		check(token).andExpect(status().isOk());
		reset(token, "a brand new passphrase").andExpect(status().isNoContent());

		expectInvalidToken(check(token));
	}

	@Test
	void aResetLinkDoesNotCheckAsAnInvitationAndADeactivatedUserFailsTheCheck() throws Exception {
		var token = resetToken();
		mvc.perform(post("/api/v1/auth/activate/check").contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\": \"" + token + "\"}"))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-token"));

		jdbc.update("UPDATE app_user SET status = 'DEACTIVATED' WHERE id = ?", userId);
		expectInvalidToken(check(token));
	}

	@Test
	void aResetLinkWorksOnce() throws Exception {
		var token = resetToken();
		reset(token, "a brand new passphrase").andExpect(status().isNoContent());

		expectInvalidToken(reset(token, "yet another passphrase"));
	}

	@Test
	void onlyTheNewestResetLinkWorks() throws Exception {
		var first = resetToken();
		var second = resetToken();

		expectInvalidToken(reset(first, "a brand new passphrase"));
		reset(second, "a brand new passphrase").andExpect(status().isNoContent());
	}

	@Test
	void anExpiredResetLinkIsRejected() throws Exception {
		var token = resetToken();
		jdbc.update("UPDATE user_token SET expires_at = now() - interval '1 second' WHERE user_id = ?", userId);

		expectInvalidToken(reset(token, "a brand new passphrase"));
		login(TestAuth.PASSWORD).andExpect(status().isOk());
	}

	@Test
	void aRejectedPasswordDoesNotUseUpTheLink() throws Exception {
		var token = resetToken();

		reset(token, "short")
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-password"));
		reset(token, "a brand new passphrase").andExpect(status().isNoContent());
	}

	@Test
	void aResetLinkCannotActivateAndADeactivatedUserCannotReset() throws Exception {
		var token = resetToken();
		mvc.perform(post("/api/v1/auth/activate").contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\": \"" + token + "\", \"displayName\": \"X\", \"password\": \"a long passphrase\"}"))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-token"));

		jdbc.update("UPDATE app_user SET status = 'DEACTIVATED' WHERE id = ?", userId);
		expectInvalidToken(reset(token, "a brand new passphrase"));
	}

	@Test
	void badRequestsAre400() throws Exception {
		mvc.perform(post("/api/v1/auth/forgot-password").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isBadRequest());
		mvc.perform(post("/api/v1/auth/reset-password").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isBadRequest());
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	private String resetToken() throws Exception {
		forgot(email).andExpect(status().isAccepted());
		return RecordingMailer.tokenIn(mailer.lastTo(email));
	}

	private ResultActions forgot(String address) throws Exception {
		return mvc.perform(post("/api/v1/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\": \"" + address + "\"}"));
	}

	private ResultActions reset(String token, String password) throws Exception {
		return mvc.perform(post("/api/v1/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\": \"" + token + "\", \"password\": \"" + password + "\"}"));
	}

	private ResultActions check(String token) throws Exception {
		return mvc.perform(post("/api/v1/auth/reset-password/check").contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\": \"" + token + "\"}"));
	}

	private ResultActions login(String password) throws Exception {
		return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\": \"" + email + "\", \"password\": \"" + password + "\"}"));
	}

	private static void expectInvalidToken(ResultActions result) throws Exception {
		result.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-token"));
	}

}
