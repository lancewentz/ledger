package com.lance.ledger.business;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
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
import com.lance.ledger.auth.TestAuth;

/** Member management by business admins (DESIGN.md §7.5) and the last-admin rule A4. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class MemberApiTests {

	private static final String PROBLEMS = "https://ledger.example/problems/";

	@Autowired
	WebApplicationContext context;

	@Autowired
	JdbcTemplate jdbc;

	long business;
	long admin;
	long user;
	String members;
	MockMvc asAdmin;
	MockMvc asUser;

	@BeforeEach
	void businessWithAnAdminAndAUser() {
		business = TestBusinesses.create(jdbc);
		admin = TestBusinesses.adminOf(jdbc, business);
		user = TestAuth.createUser(jdbc, "member", false);
		TestBusinesses.addMember(jdbc, business, user, MembershipRole.USER);
		members = TestBusinesses.path(business) + "/members";
		asAdmin = TestAuth.mvcAs(context, admin);
		asUser = TestAuth.mvcAs(context, user);
	}

	@Test
	void anyMemberCanListAndReadMembers() throws Exception {
		for (var mvc : List.of(asAdmin, asUser)) {
			mvc.perform(get(members))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(2)))
				.andExpect(jsonPath("$[?(@.userId == %d)].role".formatted(admin)).value("BUSINESS_ADMIN"))
				.andExpect(jsonPath("$[?(@.userId == %d)].role".formatted(user)).value("USER"));
			mvc.perform(get(members + "/" + user))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.email").value(TestAuth.emailOf(jdbc, user)))
				.andExpect(jsonPath("$.active").value(true))
				.andExpect(jsonPath("$.userStatus").value("ACTIVE"));
		}
		asUser.perform(get(members).param("q", "MEMBER-")).andExpect(jsonPath("$", hasSize(1)));
		asUser.perform(get(members + "/" + Long.MAX_VALUE)).andExpect(status().isNotFound());
	}

	@Test
	void usersCannotChangeMembers() throws Exception {
		expectAdminRequired(asUser.perform(post(members).contentType(MediaType.APPLICATION_JSON)
			.content(invite(TestAuth.uniqueEmail("x"), "USER"))));
		expectAdminRequired(asUser.perform(put(members + "/" + admin).contentType(MediaType.APPLICATION_JSON)
			.content(role("USER"))));
		expectAdminRequired(asUser.perform(post(members + "/" + admin + "/deactivate")));
		expectAdminRequired(asUser.perform(post(members + "/" + user + "/activate")));
	}

	@Test
	void invitingANewEmailCreatesAnInvitedUser() throws Exception {
		var email = TestAuth.uniqueEmail("New.Person");

		asAdmin.perform(post(members).contentType(MediaType.APPLICATION_JSON).content(invite(email, "USER")))
			.andExpect(status().isCreated())
			.andExpect(header().string("Location", matchesPattern(".*" + members + "/\\d+$")))
			.andExpect(jsonPath("$.email").value(email.toLowerCase()))
			.andExpect(jsonPath("$.displayName").value("Invitee"))
			.andExpect(jsonPath("$.role").value("USER"))
			.andExpect(jsonPath("$.active").value(true))
			.andExpect(jsonPath("$.userStatus").value("INVITED"));

		// Invited users have no password until they activate through the emailed link, so they can't log in yet.
		TestAuth.anonymousMvc(context).perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"" + email + "\", \"password\": \"anything\"}"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void invitingAnExistingAccountAddsTheBusinessToIt() throws Exception {
		long other = TestAuth.createUser(jdbc, "elsewhere", false);
		TestBusinesses.addMember(jdbc, TestBusinesses.create(jdbc), other, MembershipRole.BUSINESS_ADMIN);

		asAdmin.perform(post(members).contentType(MediaType.APPLICATION_JSON)
				.content(invite(TestAuth.emailOf(jdbc, other), "BUSINESS_ADMIN")))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.userId").value(other))
			.andExpect(jsonPath("$.displayName").value("Test elsewhere"))
			.andExpect(jsonPath("$.userStatus").value("ACTIVE"));

		var asOther = TestAuth.mvcAs(context, other);
		asOther.perform(get("/api/v1/auth/me")).andExpect(jsonPath("$.businesses", hasSize(2)));
		asOther.perform(get(TestBusinesses.path(business) + "/accounts")).andExpect(status().isOk());
	}

	@Test
	void invitingAnExistingMemberIs409() throws Exception {
		var email = TestAuth.emailOf(jdbc, user);
		asAdmin.perform(post(members).contentType(MediaType.APPLICATION_JSON).content(invite(email, "USER")))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "already-member"));

		asAdmin.perform(post(members + "/" + user + "/deactivate")).andExpect(status().isOk());
		asAdmin.perform(post(members).contentType(MediaType.APPLICATION_JSON).content(invite(email, "USER")))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "inactive-member"));
	}

	@Test
	void systemAdminsAndDeactivatedUsersCannotBeInvited() throws Exception {
		var sysadmin = TestAuth.emailOf(jdbc, TestAuth.createUser(jdbc, "sysadmin", true));
		asAdmin.perform(post(members).contentType(MediaType.APPLICATION_JSON).content(invite(sysadmin, "USER")))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "system-admin-cannot-be-member"));

		long gone = TestAuth.createUser(jdbc, "gone", false);
		jdbc.update("UPDATE app_user SET status = 'DEACTIVATED' WHERE id = ?", gone);
		asAdmin.perform(post(members).contentType(MediaType.APPLICATION_JSON)
				.content(invite(TestAuth.emailOf(jdbc, gone), "USER")))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "user-deactivated"));
	}

	@Test
	void invalidInviteIs400() throws Exception {
		asAdmin.perform(post(members).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"nope\", \"displayName\": \"\", \"role\": \"OWNER\"}"))
			.andExpect(status().isBadRequest());
		asAdmin.perform(post(members).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"nope\", \"displayName\": \"\", \"role\": null}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors", hasSize(3)));
	}

	@Test
	void adminsCanPromoteAndDemote() throws Exception {
		asAdmin.perform(put(members + "/" + user).contentType(MediaType.APPLICATION_JSON).content(role("BUSINESS_ADMIN")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.role").value("BUSINESS_ADMIN"));
		// The promoted user can now manage members, including demoting the original admin.
		asUser.perform(put(members + "/" + admin).contentType(MediaType.APPLICATION_JSON).content(role("USER")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.role").value("USER"));
		expectAdminRequired(asAdmin.perform(post(members + "/" + user + "/deactivate")));
	}

	@Test
	void a4TheLastBusinessAdminCannotBeDemotedOrRemoved() throws Exception {
		asAdmin.perform(put(members + "/" + admin).contentType(MediaType.APPLICATION_JSON).content(role("USER")))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "last-business-admin"));
		asAdmin.perform(post(members + "/" + admin + "/deactivate"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "last-business-admin"));
		asAdmin.perform(get(members + "/" + admin))
			.andExpect(jsonPath("$.role").value("BUSINESS_ADMIN"))
			.andExpect(jsonPath("$.active").value(true));

		// With a second admin, the first may step down.
		asAdmin.perform(put(members + "/" + user).contentType(MediaType.APPLICATION_JSON).content(role("BUSINESS_ADMIN")))
			.andExpect(status().isOk());
		asAdmin.perform(post(members + "/" + admin + "/deactivate")).andExpect(status().isOk());
	}

	@Test
	void deactivatedMemberLosesAccessUntilReactivated() throws Exception {
		var accounts = TestBusinesses.path(business) + "/accounts";
		asUser.perform(get(accounts)).andExpect(status().isOk());

		asAdmin.perform(post(members + "/" + user + "/deactivate"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.active").value(false));
		asUser.perform(get(accounts)).andExpect(status().isNotFound());
		asAdmin.perform(get(members).param("active", "false")).andExpect(jsonPath("$", hasSize(1)));

		asAdmin.perform(post(members + "/" + user + "/activate"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.active").value(true));
		asUser.perform(get(accounts)).andExpect(status().isOk());
	}

	@Test
	void unknownMemberIs404() throws Exception {
		asAdmin.perform(put(members + "/" + Long.MAX_VALUE).contentType(MediaType.APPLICATION_JSON).content(role("USER")))
			.andExpect(status().isNotFound());
		asAdmin.perform(post(members + "/" + Long.MAX_VALUE + "/deactivate")).andExpect(status().isNotFound());
		asAdmin.perform(post(members + "/" + Long.MAX_VALUE + "/activate")).andExpect(status().isNotFound());
	}

	/** A4 under concurrency: two admins demoting each other at once leave exactly one admin. */
	@RepeatedTest(3)
	void twoAdminsDemotingEachOtherLeaveOneAdmin() throws Exception {
		jdbc.update("UPDATE business_membership SET role = 'BUSINESS_ADMIN' WHERE business_id = ? AND user_id = ?",
				business, user);

		var start = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(2);
		try {
			List<Callable<Integer>> demotions = List.of(() -> demote(start, asAdmin, user),
					() -> demote(start, asUser, admin));
			var futures = new ArrayList<java.util.concurrent.Future<Integer>>();
			for (var demotion : demotions) {
				futures.add(pool.submit(demotion));
			}
			start.countDown();
			var statuses = new ArrayList<Integer>();
			for (var future : futures) {
				statuses.add(future.get(60, TimeUnit.SECONDS));
			}

			// One demotion wins. The other is refused: 409 if it got past the role check and then found the last
			// admin, or 403 if the winner had already committed, so its caller was no longer an admin.
			assertThat(statuses).containsOnlyOnce(200);
			assertThat(statuses).filteredOn(s -> s != 200).singleElement().isIn(409, 403);
			assertThat(jdbc.queryForObject("""
					SELECT count(*) FROM business_membership
					 WHERE business_id = ? AND role = 'BUSINESS_ADMIN' AND active""", Long.class, business))
				.isOne();
		}
		finally {
			pool.shutdownNow();
		}
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	private int demote(CountDownLatch start, MockMvc mvc, long target) throws Exception {
		start.await();
		return mvc.perform(put(members + "/" + target).contentType(MediaType.APPLICATION_JSON).content(role("USER")))
			.andReturn().getResponse().getStatus();
	}

	private static void expectAdminRequired(ResultActions result) throws Exception {
		result.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "business-admin-required"));
	}

	private static String invite(String email, String role) {
		return "{\"email\": \"" + email + "\", \"displayName\": \"Invitee\", \"role\": \"" + role + "\"}";
	}

	private static String role(String role) {
		return "{\"role\": \"" + role + "\"}";
	}

}
