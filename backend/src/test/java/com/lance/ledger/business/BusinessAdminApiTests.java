package com.lance.ledger.business;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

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
import com.lance.ledger.auth.TestAuth;

/** System-admin business endpoints (DESIGN.md §7.6) and the suspension rule A2 (§5.4), as a system admin. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class BusinessAdminApiTests {

	private static final String ADMIN = "/api/v1/admin/businesses";
	private static final String PROBLEMS = "https://ledger.example/problems/";

	@Autowired
	WebApplicationContext context;

	@Autowired
	JdbcTemplate jdbc;

	MockMvc mvc;
	String prefix;

	@BeforeEach
	void asSystemAdmin() {
		prefix = UUID.randomUUID().toString().substring(0, 8);
		mvc = TestAuth.mvcAs(context, TestAuth.createUser(jdbc, "sysadmin", true));
	}

	@Test
	void onboardingCreatesTheBusinessAndInvitesItsFirstAdmin() throws Exception {
		var email = TestAuth.uniqueEmail("Owner");
		var json = mvc.perform(post(ADMIN).contentType(MediaType.APPLICATION_JSON)
				.content(body("  Acme " + prefix + " ", email, "Olive Owner")))
			.andExpect(status().isCreated())
			.andExpect(header().string("Location", matchesPattern(".*" + ADMIN + "/\\d+$")))
			.andExpect(jsonPath("$.id").isNumber())
			.andExpect(jsonPath("$.name").value("Acme " + prefix))
			.andExpect(jsonPath("$.status").value("ACTIVE"))
			.andExpect(jsonPath("$.memberCount").value(1))
			.andExpect(jsonPath("$.createdAt").isString())
			.andReturn().getResponse().getContentAsString();

		mvc.perform(get(ADMIN + "/" + idOf(json) + "/members"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].email").value(email.toLowerCase()))
			.andExpect(jsonPath("$[0].displayName").value("Olive Owner"))
			.andExpect(jsonPath("$[0].role").value("BUSINESS_ADMIN"))
			.andExpect(jsonPath("$[0].active").value(true))
			.andExpect(jsonPath("$[0].userStatus").value("INVITED"));
	}

	@Test
	void onboardingWithAnExistingAccountAddsItDirectly() throws Exception {
		long existing = TestAuth.createUser(jdbc, "existing", false);
		var email = TestAuth.emailOf(jdbc, existing);

		long id = create("Second " + prefix, email);

		mvc.perform(get(ADMIN + "/" + id + "/members"))
			.andExpect(jsonPath("$[0].userId").value(existing))
			.andExpect(jsonPath("$[0].userStatus").value("ACTIVE"));
	}

	@Test
	void onboardingRejectsASystemAdminAsFirstAdmin() throws Exception {
		var sysadminEmail = TestAuth.emailOf(jdbc, TestAuth.createUser(jdbc, "other-sysadmin", true));

		mvc.perform(post(ADMIN).contentType(MediaType.APPLICATION_JSON).content(body("X " + prefix, sysadminEmail, "X")))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "system-admin-cannot-be-member"));
		mvc.perform(get(ADMIN).param("q", "X " + prefix)).andExpect(jsonPath("$.totalElements").value(0));
	}

	@Test
	void invalidCreateIs400() throws Exception {
		mvc.perform(post(ADMIN).contentType(MediaType.APPLICATION_JSON).content(body(" ", "not-an-email", "")))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[*].field").value(org.hamcrest.Matchers.containsInAnyOrder(
					"admin.displayName", "admin.email", "name")));
		mvc.perform(post(ADMIN).contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"No admin\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("admin"));
	}

	@Test
	void getAndRename() throws Exception {
		long id = create("Old " + prefix);

		mvc.perform(get(ADMIN + "/" + id)).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Old " + prefix));
		mvc.perform(put(ADMIN + "/" + id).contentType(MediaType.APPLICATION_JSON).content(name("New " + prefix)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("New " + prefix));
		mvc.perform(get(ADMIN + "/" + id)).andExpect(jsonPath("$.name").value("New " + prefix));
	}

	@Test
	void unknownBusinessIs404() throws Exception {
		mvc.perform(get(ADMIN + "/" + Long.MAX_VALUE))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "not-found"));
		mvc.perform(put(ADMIN + "/" + Long.MAX_VALUE).contentType(MediaType.APPLICATION_JSON).content(name("X")))
			.andExpect(status().isNotFound());
		mvc.perform(post(ADMIN + "/" + Long.MAX_VALUE + "/suspend")).andExpect(status().isNotFound());
		mvc.perform(post(ADMIN + "/" + Long.MAX_VALUE + "/reactivate")).andExpect(status().isNotFound());
		mvc.perform(get(ADMIN + "/" + Long.MAX_VALUE + "/members")).andExpect(status().isNotFound());
	}

	@Test
	void listFiltersByNameAndStatusAndPaginates() throws Exception {
		create(prefix + " Gamma");
		long suspended = create(prefix + " Alpha");
		create(prefix + " Beta");
		mvc.perform(post(ADMIN + "/" + suspended + "/suspend")).andExpect(status().isOk());

		mvc.perform(get(ADMIN).param("q", prefix).param("size", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalElements").value(3))
			.andExpect(jsonPath("$.content", hasSize(2)))
			.andExpect(jsonPath("$.content[0].name").value(prefix + " Alpha"))
			.andExpect(jsonPath("$.content[0].memberCount").value(1))
			.andExpect(jsonPath("$.content[1].name").value(prefix + " Beta"));
		mvc.perform(get(ADMIN).param("q", prefix.toUpperCase()).param("status", "SUSPENDED"))
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].id").value(suspended));
		mvc.perform(get(ADMIN).param("q", prefix).param("sort", "name,desc"))
			.andExpect(jsonPath("$.content[0].name").value(prefix + " Gamma"));
	}

	@Test
	void badListParametersAre400() throws Exception {
		mvc.perform(get(ADMIN).param("status", "CLOSED")).andExpect(status().isBadRequest());
		mvc.perform(get(ADMIN).param("sort", "nextEntryNumber"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parameter"));
	}

	/** Lockout repair: an existing member is promoted and reactivated; a new email is invited as admin. */
	@Test
	void addAdminPromotesOrInvites() throws Exception {
		long business = TestBusinesses.create(jdbc);
		long member = TestAuth.createUser(jdbc, "member", false);
		TestBusinesses.addMember(jdbc, business, member, MembershipRole.USER);
		jdbc.update("UPDATE business_membership SET active = FALSE WHERE business_id = ? AND user_id = ?", business,
				member);

		mvc.perform(post(ADMIN + "/" + business + "/admins").contentType(MediaType.APPLICATION_JSON)
				.content(admin(TestAuth.emailOf(jdbc, member), "Ignored")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.userId").value(member))
			.andExpect(jsonPath("$.role").value("BUSINESS_ADMIN"))
			.andExpect(jsonPath("$.active").value(true));
		mvc.perform(post(ADMIN + "/" + business + "/admins").contentType(MediaType.APPLICATION_JSON)
				.content(admin(TestAuth.uniqueEmail("rescuer"), "Rescuer")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.userStatus").value("INVITED"));
		mvc.perform(get(ADMIN + "/" + business)).andExpect(jsonPath("$.memberCount").value(3));
	}

	/** A2: a suspended business answers its members with 403 and keeps its data; reactivating restores access. */
	@Test
	void suspendedBusinessIsForbiddenToMembersUntilReactivated() throws Exception {
		long id = TestBusinesses.create(jdbc);
		var member = TestAuth.mvcAs(context, TestBusinesses.adminOf(jdbc, id));
		var accounts = TestBusinesses.path(id) + "/accounts";
		member.perform(post(accounts).contentType(MediaType.APPLICATION_JSON)
				.content("{\"code\": \"1000\", \"name\": \"Cash\", \"type\": \"ASSET\"}"))
			.andExpect(status().isCreated());

		mvc.perform(post(ADMIN + "/" + id + "/suspend"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("SUSPENDED"));

		for (var path : new String[] { accounts, TestBusinesses.path(id) + "/journal-entries",
				TestBusinesses.path(id) + "/reports/trial-balance", TestBusinesses.path(id) + "/members" }) {
			member.perform(get(path))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.type").value(PROBLEMS + "business-suspended"))
				.andExpect(jsonPath("$.status").value(403));
		}
		member.perform(post(accounts).contentType(MediaType.APPLICATION_JSON)
				.content("{\"code\": \"1100\", \"name\": \"Bank\", \"type\": \"ASSET\"}"))
			.andExpect(status().isForbidden());
		// The member still sees the business in their list, marked suspended; system admins can still manage it.
		member.perform(get("/api/v1/auth/me"))
			.andExpect(jsonPath("$.businesses[?(@.id == %d)].status".formatted(id)).value("SUSPENDED"));
		mvc.perform(get(ADMIN + "/" + id)).andExpect(status().isOk());

		mvc.perform(post(ADMIN + "/" + id + "/reactivate"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("ACTIVE"));
		member.perform(get(accounts))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].code").value("1000"));
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	private static String name(String name) {
		return "{\"name\": \"" + name + "\"}";
	}

	private static String admin(String email, String displayName) {
		return "{\"email\": \"" + email + "\", \"displayName\": \"" + displayName + "\"}";
	}

	private static String body(String name, String adminEmail, String adminName) {
		return "{\"name\": \"" + name + "\", \"admin\": " + admin(adminEmail, adminName) + "}";
	}

	private ResultActions createRaw(String name, String adminEmail) throws Exception {
		return mvc.perform(post(ADMIN).contentType(MediaType.APPLICATION_JSON).content(body(name, adminEmail, "Owner")));
	}

	private long create(String name) throws Exception {
		return create(name, TestAuth.uniqueEmail("owner"));
	}

	private long create(String name, String adminEmail) throws Exception {
		return idOf(createRaw(name, adminEmail).andExpect(status().isCreated()).andReturn().getResponse()
			.getContentAsString());
	}

	private static long idOf(String json) {
		return ((Number) JsonPath.read(json, "$.id")).longValue();
	}

}
