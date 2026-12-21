package com.lance.ledger.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;
import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.auth.TestAuth;
import com.lance.ledger.business.MembershipRole;
import com.lance.ledger.business.TestBusinesses;

/**
 * Usage statistics for system admins (DESIGN.md §6.8, §7.6). The database is shared with other test classes, so
 * summary assertions compare before and after, and list assertions filter on names this test made.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class UsageApiTests {

	private static final String USAGE = "/api/v1/admin/usage";

	@Autowired
	WebApplicationContext context;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	JdbcConnectionDetails db;

	@Autowired
	UsageRepository repository;

	MockMvc admin;
	String prefix;

	@BeforeEach
	void asSystemAdmin() {
		prefix = "usage-" + UUID.randomUUID().toString().substring(0, 8);
		admin = TestAuth.mvcAs(context, TestAuth.createUser(jdbc, prefix + "-sysadmin", true));
	}

	@Test
	void onlySystemAdminsSeeUsage() throws Exception {
		long business = TestBusinesses.create(jdbc);
		var businessAdmin = TestAuth.mvcAs(context, TestBusinesses.adminOf(jdbc, business));

		businessAdmin.perform(get(USAGE)).andExpect(status().isForbidden());
		businessAdmin.perform(get(USAGE + "/businesses")).andExpect(status().isForbidden());
		TestAuth.anonymousMvc(context).perform(get(USAGE)).andExpect(status().isUnauthorized());
	}

	@Test
	void businessesShowMembersAndPostingsButNoAccountingData() throws Exception {
		long busy = business("busy");
		long idle = business("idle");
		TestBusinesses.addMember(jdbc, busy, TestAuth.createUser(jdbc, prefix + "-member", false), MembershipRole.USER);
		postEntries(busy, 2);

		// Default sort: least recently posted first, never-posted counting as the oldest.
		var json = admin.perform(get(USAGE + "/businesses").param("q", prefix))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalElements").value(2))
			.andExpect(jsonPath("$.content[0].id").value(idle))
			.andExpect(jsonPath("$.content[0].memberCount").value(1))
			.andExpect(jsonPath("$.content[0].entriesLast30Days").value(0))
			.andExpect(jsonPath("$.content[0].totalEntries").value(0))
			.andExpect(jsonPath("$.content[0].lastPostedAt").isEmpty())
			.andExpect(jsonPath("$.content[0].status").value("ACTIVE"))
			.andExpect(jsonPath("$.content[1].id").value(busy))
			.andExpect(jsonPath("$.content[1].memberCount").value(2))
			.andExpect(jsonPath("$.content[1].entriesLast30Days").value(2))
			.andExpect(jsonPath("$.content[1].totalEntries").value(2))
			.andExpect(jsonPath("$.content[1].lastPostedAt").isString())
			.andReturn().getResponse().getContentAsString();
		assertThat(json).doesNotContain("Usage test", "100.00", "Account ");

		admin.perform(get(USAGE + "/businesses").param("q", prefix).param("sort", "lastPostedAt,desc"))
			.andExpect(jsonPath("$.content[0].id").value(busy));
		admin.perform(get(USAGE + "/businesses").param("q", prefix).param("sort", "totalEntries,desc"))
			.andExpect(jsonPath("$.content[0].id").value(busy));
		admin.perform(get(USAGE + "/businesses").param("q", prefix).param("size", "1").param("page", "1"))
			.andExpect(jsonPath("$.content", hasSize(1)))
			.andExpect(jsonPath("$.content[0].id").value(busy))
			.andExpect(jsonPath("$.totalPages").value(2));

		jdbc.update("UPDATE business SET status = 'SUSPENDED' WHERE id = ?", idle);
		admin.perform(get(USAGE + "/businesses").param("q", prefix).param("status", "SUSPENDED"))
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].id").value(idle));
	}

	@Test
	void unknownSortIs400() throws Exception {
		admin.perform(get(USAGE + "/businesses").param("sort", "description")).andExpect(status().isBadRequest());
		admin.perform(get(USAGE + "/businesses").param("sort", "b.name; DROP TABLE business"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void summaryCountsUsersAndPostings() throws Exception {
		var before = summary();
		long business = TestBusinesses.create(jdbc);
		long user = TestAuth.createUser(jdbc, prefix + "-user", false);
		TestBusinesses.addMember(jdbc, business, user, MembershipRole.USER);
		jdbc.update("INSERT INTO app_user (email, display_name, status) VALUES (?, 'Invited', 'INVITED')",
				TestAuth.uniqueEmail(prefix + "-invited"));
		login(TestAuth.emailOf(jdbc, user));
		postEntries(business, 3);

		// Test classes run one after another, so the differences are exactly what this test did.
		var after = summary();
		assertThat(after.activeUsers() - before.activeUsers()).isEqualTo(2); // the user and the business's admin
		assertThat(after.invitedUsers() - before.invitedUsers()).isEqualTo(1);
		assertThat(after.usersLoggedInLast7Days() - before.usersLoggedInLast7Days()).isEqualTo(1);
		assertThat(after.usersLoggedInLast30Days() - before.usersLoggedInLast30Days()).isEqualTo(1);
		assertThat(after.activeBusinesses() - before.activeBusinesses()).isEqualTo(1);
		assertThat(after.businessesPostedLast30Days() - before.businessesPostedLast30Days()).isEqualTo(1);
		assertThat(after.entriesPostedLast30Days() - before.entriesPostedLast30Days()).isEqualTo(3);

		// System admins run the installation; their logins are recorded but not counted as usage.
		long otherAdmin = TestAuth.createUser(jdbc, prefix + "-admin2", true);
		login(TestAuth.emailOf(jdbc, otherAdmin));
		assertThat(TestAuth.lastLoginAt(jdbc, TestAuth.emailOf(jdbc, otherAdmin))).isNotNull();
		assertThat(summary()).isEqualTo(after);
	}

	@Test
	void theWindowCountsEntriesByWhenTheyWerePosted() throws Exception {
		long business = business("window");
		postEntries(business, 2);
		var byName = PageRequest.of(0, 20, Sort.by("name"));

		var now = repository.businesses(Instant.now().minus(Duration.ofDays(30)), null, "%" + prefix + "%", byName);
		var later = repository.businesses(Instant.now().plus(Duration.ofHours(1)), null, "%" + prefix + "%", byName);

		assertThat(now.getContent()).singleElement()
			.satisfies(b -> assertThat(b.entriesLast30Days()).isEqualTo(2))
			.satisfies(b -> assertThat(b.totalEntries()).isEqualTo(2));
		assertThat(later.getContent()).singleElement()
			.satisfies(b -> assertThat(b.entriesLast30Days()).isZero())
			.satisfies(b -> assertThat(b.totalEntries()).isEqualTo(2))
			.satisfies(b -> assertThat(b.lastPostedAt()).isNotNull());
	}

	@Test
	void rowLevelSecurityStillHidesJournalRowsAndOnlyTheAppRoleMayCallTheFunction() throws Exception {
		long business = business("rls");
		postEntries(business, 1);

		// The application's pooled connection (ledger_app) with no business in scope: no journal rows at all, yet the
		// function counts them.
		assertThat(jdbc.queryForObject("SELECT count(*) FROM journal_entry WHERE business_id = ?", Long.class, business))
			.isZero();
		assertThat(jdbc.queryForObject("SELECT total_entries FROM business_activity(now()) WHERE business_id = ?",
				Long.class, business)).isEqualTo(1);
		// EXECUTE is granted to ledger_app and not to PUBLIC.
		TestBusinesses.asOwner(db, owner -> {
			assertThat(owner.queryForObject(
					"SELECT has_function_privilege('ledger_app', 'business_activity(timestamptz)', 'EXECUTE')",
					Boolean.class)).isTrue();
			assertThat(owner.queryForObject("""
					SELECT bool_or(acl.grantee = 0) FROM pg_proc p, aclexplode(p.proacl) acl
					 WHERE p.proname = 'business_activity'""", Boolean.class)).isFalse();
			assertThat(owner.queryForObject(
					"SELECT prosecdef FROM pg_proc WHERE proname = 'business_activity'", Boolean.class)).isTrue();
			return null;
		});
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	/** A business named with this test's prefix, so a {@code ?q=} filter finds only this test's businesses. */
	private long business(String name) {
		long id = TestBusinesses.create(jdbc);
		jdbc.update("UPDATE business SET name = ? WHERE id = ?", prefix + " " + name, id);
		return id;
	}

	/** Posts {@code count} balanced entries through the API as the business's admin. */
	private void postEntries(long business, int count) throws Exception {
		var mvc = TestAuth.mvcAs(context, TestBusinesses.adminOf(jdbc, business));
		long cash = account(mvc, business, "1000", "ASSET");
		long equity = account(mvc, business, "3000", "EQUITY");
		for (int i = 0; i < count; i++) {
			mvc.perform(post(TestBusinesses.path(business) + "/journal-entries").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"entryDate": "2024-03-15", "description": "Usage test", "lines": [
						  {"accountId": %d, "debit": "100.00"}, {"accountId": %d, "credit": "100.00"}]}
						""".formatted(cash, equity)))
				.andExpect(status().isCreated());
		}
	}

	private static long account(MockMvc mvc, long business, String code, String type) throws Exception {
		var json = mvc.perform(post(TestBusinesses.path(business) + "/accounts").contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\": \"%s\", \"name\": \"Account %s\", \"type\": \"%s\"}".formatted(code, code, type)))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(json, "$.id")).longValue();
	}

	private void login(String email) throws Exception {
		TestAuth.anonymousMvc(context).perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\": \"%s\", \"password\": \"%s\"}".formatted(email, TestAuth.PASSWORD)))
			.andExpect(status().isOk());
	}

	private UsageSummary summary() throws Exception {
		var json = admin.perform(get(USAGE)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return new UsageSummary(number(json, "activeUsers"), number(json, "usersLoggedInLast7Days"),
				number(json, "usersLoggedInLast30Days"), number(json, "invitedUsers"), number(json, "activeBusinesses"),
				number(json, "businessesPostedLast30Days"), number(json, "entriesPostedLast30Days"));
	}

	private static long number(String json, String field) {
		return ((Number) JsonPath.read(json, "$." + field)).longValue();
	}

}
