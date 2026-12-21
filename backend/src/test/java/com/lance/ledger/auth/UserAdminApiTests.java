package com.lance.ledger.auth;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.business.MembershipRole;
import com.lance.ledger.business.TestBusinesses;

/** System administration of users (DESIGN.md §7.6) and the rules A4, A5, A6 as they apply to it. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class UserAdminApiTests {

	private static final String USERS = "/api/v1/admin/users";
	private static final String PROBLEMS = "https://ledger.example/problems/";

	@Autowired
	WebApplicationContext context;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	JdbcConnectionDetails db;

	long sysadmin;
	MockMvc mvc;
	String prefix;

	@BeforeEach
	void asSystemAdmin() {
		prefix = "ua" + UUID.randomUUID().toString().substring(0, 6);
		sysadmin = TestAuth.createUser(jdbc, prefix + "-sysadmin", true);
		mvc = TestAuth.mvcAs(context, sysadmin);
	}

	@Test
	void listFiltersAndCountsBusinesses() throws Exception {
		long member = TestAuth.createUser(jdbc, prefix + "-member", false);
		TestBusinesses.addMember(jdbc, TestBusinesses.create(jdbc), member, MembershipRole.USER);
		TestBusinesses.addMember(jdbc, TestBusinesses.create(jdbc), member, MembershipRole.USER);

		mvc.perform(get(USERS).param("q", prefix))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalElements").value(2))
			.andExpect(jsonPath("$.content[0].email").value(TestAuth.emailOf(jdbc, member)))
			.andExpect(jsonPath("$.content[0].businessCount").value(2))
			.andExpect(jsonPath("$.content[0].status").value("ACTIVE"))
			.andExpect(jsonPath("$.content[1].systemAdmin").value(true))
			.andExpect(jsonPath("$.content[1].businessCount").value(0));
		mvc.perform(get(USERS).param("q", prefix).param("systemAdmin", "true"))
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].id").value(sysadmin));
		mvc.perform(get(USERS).param("q", prefix).param("status", "DEACTIVATED"))
			.andExpect(jsonPath("$.totalElements").value(0));
		mvc.perform(get(USERS).param("sort", "passwordHash")).andExpect(status().isBadRequest());
	}

	@Test
	void listShowsLastLoginAndSortsByIt() throws Exception {
		long never = TestAuth.createUser(jdbc, prefix + "-never", false);
		long loggedIn = TestAuth.createUser(jdbc, prefix + "-loggedin", false);
		TestAuth.anonymousMvc(context).perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\": \"%s\", \"password\": \"%s\"}".formatted(TestAuth.emailOf(jdbc, loggedIn),
					TestAuth.PASSWORD)))
			.andExpect(status().isOk());

		// Never logged in counts as the oldest: last when descending, first when ascending. (The system admin's
		// MockMvc token is issued directly, not by logging in, so it has no login either.)
		mvc.perform(get(USERS).param("q", prefix).param("sort", "lastLoginAt,desc"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.content", hasSize(3)))
			.andExpect(jsonPath("$.content[0].id").value(loggedIn))
			.andExpect(jsonPath("$.content[0].lastLoginAt").isString());
		mvc.perform(get(USERS).param("q", prefix).param("sort", "lastLoginAt"))
			.andExpect(jsonPath("$.content[2].id").value(loggedIn));
		mvc.perform(get(USERS).param("q", prefix + "-never"))
			.andExpect(jsonPath("$.content[0].id").value(never))
			.andExpect(jsonPath("$.content[0].lastLoginAt").isEmpty());
	}

	@Test
	void deactivatingAUserStopsTheirTokensAndReactivatingRestoresThem() throws Exception {
		long business = TestBusinesses.create(jdbc);
		long member = TestAuth.createUser(jdbc, prefix + "-member", false);
		TestBusinesses.addMember(jdbc, business, member, MembershipRole.USER);
		var asMember = TestAuth.mvcAs(context, member);
		asMember.perform(get(TestBusinesses.path(business) + "/accounts")).andExpect(status().isOk());

		mvc.perform(post(USERS + "/" + member + "/deactivate"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("DEACTIVATED"));
		asMember.perform(get(TestBusinesses.path(business) + "/accounts")).andExpect(status().isUnauthorized());
		// Idempotent.
		mvc.perform(post(USERS + "/" + member + "/deactivate")).andExpect(status().isOk());

		mvc.perform(post(USERS + "/" + member + "/activate"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("ACTIVE"));
		asMember.perform(get(TestBusinesses.path(business) + "/accounts")).andExpect(status().isOk());
	}

	@Test
	void reactivatingAUserWhoNeverSetAPasswordMakesThemInvitedAgain() throws Exception {
		long invited = jdbc.queryForObject("""
				INSERT INTO app_user (email, display_name, status) VALUES (?, 'Invited', 'DEACTIVATED') RETURNING id""",
				Long.class, TestAuth.uniqueEmail(prefix));

		mvc.perform(post(USERS + "/" + invited + "/activate")).andExpect(jsonPath("$.status").value("INVITED"));
	}

	@Test
	void a4DeactivatingABusinessesLastAdminIs409() throws Exception {
		long business = TestBusinesses.create(jdbc);
		long admin = TestBusinesses.adminOf(jdbc, business);

		mvc.perform(post(USERS + "/" + admin + "/deactivate"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "last-business-admin"));

		long second = TestAuth.createUser(jdbc, prefix + "-second", false);
		TestBusinesses.addMember(jdbc, business, second, MembershipRole.BUSINESS_ADMIN);
		mvc.perform(post(USERS + "/" + admin + "/deactivate")).andExpect(status().isOk());
	}

	/**
	 * A5. System admins are shared by the whole test database, so this first deactivates every other system admin
	 * (as the owner), leaving this test's two.
	 */
	@Test
	void a5TheLastSystemAdminCannotBeDeactivated() throws Exception {
		long other = TestAuth.createUser(jdbc, prefix + "-other", true);
		TestBusinesses.asOwner(db, owner -> owner.update(
				"UPDATE app_user SET status = 'DEACTIVATED' WHERE system_admin AND id NOT IN (?, ?)", sysadmin, other));

		mvc.perform(post(USERS + "/" + other + "/deactivate")).andExpect(status().isOk());
		mvc.perform(post(USERS + "/" + sysadmin + "/deactivate"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "last-system-admin"));
		mvc.perform(get(USERS).param("q", prefix).param("systemAdmin", "true").param("status", "ACTIVE"))
			.andExpect(jsonPath("$.content", hasSize(1)));
	}

	@Test
	void invitingASystemAdmin() throws Exception {
		var email = TestAuth.uniqueEmail(prefix + "-new");
		mvc.perform(post("/api/v1/admin/system-admins").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"" + email + "\", \"displayName\": \"New Admin\"}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.email").value(email))
			.andExpect(jsonPath("$.systemAdmin").value(true))
			.andExpect(jsonPath("$.status").value("INVITED"));

		// A6: an existing account can't also be a system admin.
		var member = TestAuth.emailOf(jdbc, TestAuth.createUser(jdbc, prefix + "-member", false));
		mvc.perform(post("/api/v1/admin/system-admins").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"" + member + "\", \"displayName\": \"X\"}"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "email-in-use"));
		mvc.perform(post("/api/v1/admin/system-admins").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"bad\", \"displayName\": \"\"}"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void unknownUserIs404() throws Exception {
		mvc.perform(post(USERS + "/" + Long.MAX_VALUE + "/deactivate")).andExpect(status().isNotFound());
		mvc.perform(post(USERS + "/" + Long.MAX_VALUE + "/activate")).andExpect(status().isNotFound());
	}

}
