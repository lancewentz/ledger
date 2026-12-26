package com.lance.ledger.business;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;
import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.account.AccountRepository;
import com.lance.ledger.account.AccountSummary;
import com.lance.ledger.account.StarterChart;
import com.lance.ledger.account.StarterChartService;
import com.lance.ledger.auth.TestAuth;

/**
 * The starter chart of accounts (DESIGN.md §5.6): added when onboarding ({@code starterChart}, §7.6) or later by a
 * business admin ({@code POST .../accounts/starter-chart}, §7.2), only while the business has no accounts.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class StarterChartApiTests {

	private static final String ADMIN = "/api/v1/admin/businesses";
	private static final String PROBLEMS = "https://ledger.example/problems/";

	/** Code → subtype (null for none) of every starter account. */
	private static final Map<String, String> EXPECTED = expected();

	@Autowired
	WebApplicationContext context;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	JdbcConnectionDetails db;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	BusinessRepository businesses;

	@Autowired
	MembershipRepository memberships;

	@Autowired
	MemberService members;

	@Autowired
	AccountRepository accountRepository;

	@Autowired
	StarterChartService starterChart;

	MockMvc asSystemAdmin;
	String prefix;

	@BeforeEach
	void setUp() {
		prefix = UUID.randomUUID().toString().substring(0, 8);
		asSystemAdmin = TestAuth.mvcAs(context, TestAuth.createUser(jdbc, "sysadmin", true));
	}

	@AfterEach
	void leaveBusiness() {
		TestBusinesses.exit();
	}

	// --- onboarding --------------------------------------------------------------------------------------------------

	@Test
	void onboardingWithTheStarterChartGivesTheBusinessItsAccounts() throws Exception {
		long owner = TestAuth.createUser(jdbc, "owner", false);
		var json = onboard("With " + prefix, TestAuth.emailOf(jdbc, owner), "true")
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.memberCount").value(1))
			.andReturn().getResponse().getContentAsString();
		long business = idOf(json);

		// The response is the business only: a system admin never gets accounting data (§1.2).
		assertThat(json).doesNotContain("Cash");
		expectStarterChart(TestAuth.mvcAs(context, owner), business);
	}

	@Test
	void onboardingAnInvitedAdminWithTheStarterChartStoresTheAccounts() throws Exception {
		long business = idOf(onboard("Invited " + prefix, TestAuth.uniqueEmail("invited"), "true")
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString());

		assertThat(storedAccounts(business)).isEqualTo(EXPECTED);
		assertThat(storedRetainedEarningsCode(business)).isEqualTo(StarterChart.RETAINED_EARNINGS_CODE);
	}

	@Test
	void onboardingWithoutTheStarterChartAddsNoAccounts() throws Exception {
		for (var starterChart : List.of("false", "null")) {
			long business = idOf(onboard("Without " + starterChart + " " + prefix, TestAuth.uniqueEmail("owner"),
					starterChart)
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString());
			assertThat(storedAccounts(business)).isEmpty();
			assertThat(storedRetainedEarningsCode(business)).isNull();
		}
		// A body without the field at all, as before v1.5.
		long business = idOf(asSystemAdmin
			.perform(post(ADMIN).contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\": \"Missing " + prefix + "\", \"admin\": " + admin(TestAuth.uniqueEmail("owner")) + "}"))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString());
		assertThat(storedAccounts(business)).isEmpty();
	}

	/** One transaction: if adding the chart fails, neither the business nor its accounts nor the membership remain. */
	@Test
	void aFailureWhileAddingTheChartLeavesNoBusiness() {
		var failing = new StarterChartService(accountRepository, businesses) {
			@Override
			public List<AccountSummary> addTo(long businessId) {
				starterChart.addTo(businessId);
				throw new IllegalStateException("chart failed after inserting");
			}
		};
		var service = new BusinessService(businesses, memberships, members, failing, jdbc);
		var name = "Failing " + prefix;
		var request = new BusinessCreateRequest(name, new AdminInviteRequest(TestAuth.uniqueEmail("owner"), "Owner"),
				true);

		assertThatThrownBy(() -> tx.executeWithoutResult(status -> service.create(request)))
			.hasMessage("chart failed after inserting");

		assertThat(TestBusinesses.<Long>asOwner(db, owner -> owner.queryForObject(
				"SELECT count(*) FROM business WHERE name = ?", Long.class, name))).isZero();
		assertThat(TestBusinesses.<Long>asOwner(db, owner -> owner.queryForObject("""
				SELECT count(*) FROM business_membership m JOIN app_user u ON u.id = m.user_id
				 WHERE u.email = ?""", Long.class, request.admin().email().toLowerCase()))).isZero();
	}

	// --- POST .../accounts/starter-chart -----------------------------------------------------------------------------

	@Test
	void aBusinessAdminAddsTheChartToAnEmptyBusiness() throws Exception {
		long business = TestBusinesses.create(jdbc);
		var asAdmin = TestAuth.mvcAs(context, TestBusinesses.adminOf(jdbc, business));

		asAdmin.perform(post(starterChartPath(business)))
			.andExpect(status().isCreated())
			.andExpect(header().string("Location", endsWith(TestBusinesses.path(business) + "/accounts")))
			.andExpect(jsonPath("$", hasSize(StarterChart.ACCOUNTS.size())))
			.andExpect(jsonPath("$[0].code").value("1000"))
			.andExpect(jsonPath("$[0].subtype").value("CASH"))
			.andExpect(jsonPath("$[0].active").value(true));

		expectStarterChart(asAdmin, business);
	}

	@Test
	void theChartIsAddedOnlyOnce() throws Exception {
		long business = TestBusinesses.create(jdbc);
		var asAdmin = TestAuth.mvcAs(context, TestBusinesses.adminOf(jdbc, business));
		asAdmin.perform(post(starterChartPath(business))).andExpect(status().isCreated());

		expectAccountsExist(asAdmin.perform(post(starterChartPath(business))));
		assertThat(storedAccounts(business)).hasSize(StarterChart.ACCOUNTS.size());
	}

	@Test
	void aBusinessWithOnlyAnInactiveAccountIsNotEmpty() throws Exception {
		long business = TestBusinesses.create(jdbc);
		var asAdmin = TestAuth.mvcAs(context, TestBusinesses.adminOf(jdbc, business));
		TestBusinesses.enter(business);
		tx.executeWithoutResult(status -> jdbc.update("""
				INSERT INTO account (business_id, code, name, type, active)
				VALUES (?, '9000', 'Old account', 'EXPENSE', false)""", business));
		TestBusinesses.exit();

		expectAccountsExist(asAdmin.perform(post(starterChartPath(business))));
		assertThat(storedAccounts(business)).containsOnlyKeys("9000");
	}

	@Test
	void aUserCannotAddTheChart() throws Exception {
		long business = TestBusinesses.create(jdbc);
		long user = TestAuth.createUser(jdbc, "user", false);
		TestBusinesses.addMember(jdbc, business, user, MembershipRole.USER);

		TestAuth.mvcAs(context, user).perform(post(starterChartPath(business)))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "business-admin-required"));
		assertThat(storedAccounts(business)).isEmpty();
	}

	@Test
	void anotherBusinessIsNotFound() throws Exception {
		long mine = TestBusinesses.create(jdbc);
		long other = TestBusinesses.create(jdbc);

		TestAuth.mvcAs(context, TestBusinesses.adminOf(jdbc, mine)).perform(post(starterChartPath(other)))
			.andExpect(status().isNotFound());
		assertThat(storedAccounts(other)).isEmpty();
	}

	/** The new accounts are the business's own: with another business in scope, `ledger_app` sees none of them. */
	@Test
	void theAccountsAreVisibleOnlyInTheirOwnBusiness() throws Exception {
		long business = TestBusinesses.create(jdbc);
		long other = TestBusinesses.create(jdbc);
		TestAuth.mvcAs(context, TestBusinesses.adminOf(jdbc, business)).perform(post(starterChartPath(business)))
			.andExpect(status().isCreated());

		assertThat(countAccountsSeenFrom(other, business)).isZero();
		assertThat(countAccountsSeenFrom(business, business)).isEqualTo(StarterChart.ACCOUNTS.size());
	}

	/** The business row lock makes concurrent requests run one after the other: one adds the chart, the other gets 409. */
	@RepeatedTest(3)
	void twoRequestsAtOnceAddTheChartOnce() throws Exception {
		long business = TestBusinesses.create(jdbc);
		long admin = TestBusinesses.adminOf(jdbc, business);
		var start = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(2);
		try {
			var futures = new ArrayList<Future<Integer>>();
			for (int i = 0; i < 2; i++) {
				var asAdmin = TestAuth.mvcAs(context, admin);
				futures.add(pool.submit(() -> {
					start.await();
					return asAdmin.perform(post(starterChartPath(business))).andReturn().getResponse().getStatus();
				}));
			}
			start.countDown();
			var statuses = new ArrayList<Integer>();
			for (var future : futures) {
				statuses.add(future.get(60, TimeUnit.SECONDS));
			}

			assertThat(statuses).containsExactlyInAnyOrder(201, 409);
			assertThat(storedAccounts(business)).hasSize(StarterChart.ACCOUNTS.size());
		}
		finally {
			pool.shutdownNow();
		}
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	/** The 14 accounts with their subtypes through the API, and 3900 as the Retained Earnings account. */
	private void expectStarterChart(MockMvc asMember, long business) throws Exception {
		var json = asMember.perform(get(TestBusinesses.path(business) + "/accounts").param("size", "100"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalElements").value(StarterChart.ACCOUNTS.size()))
			.andReturn().getResponse().getContentAsString();
		List<String> codes = JsonPath.read(json, "$.content[*].code");
		List<String> subtypes = JsonPath.read(json, "$.content[*].subtype");
		var listed = new java.util.LinkedHashMap<String, String>();
		for (int i = 0; i < codes.size(); i++) {
			listed.put(codes.get(i), subtypes.get(i));
		}
		assertThat(listed).isEqualTo(EXPECTED);
		assertThat(JsonPath.<List<Boolean>>read(json, "$.content[*].active")).containsOnly(true);
		assertThat(JsonPath.<List<Object>>read(json, "$.content[*].parentId")).containsOnlyNulls();

		asMember.perform(get(TestBusinesses.path(business) + "/settings"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.fiscalYearEndMonth").value(12))
			.andExpect(jsonPath("$.retainedEarningsAccount.code").value(StarterChart.RETAINED_EARNINGS_CODE))
			.andExpect(jsonPath("$.retainedEarningsAccount.name").value("Retained Earnings"));
	}

	private static void expectAccountsExist(ResultActions result) throws Exception {
		result.andExpect(status().isConflict()).andExpect(jsonPath("$.type").value(PROBLEMS + "accounts-exist"));
	}

	/** Code → subtype of the business's accounts, read as the owner (no row-level security). */
	private Map<String, String> storedAccounts(long business) {
		var stored = new java.util.LinkedHashMap<String, String>();
		TestBusinesses.asOwner(db, owner -> {
			owner.query("SELECT code, subtype FROM account WHERE business_id = ? ORDER BY code",
					rs -> {
						stored.put(rs.getString("code"), rs.getString("subtype"));
					}, business);
			return null;
		});
		return stored;
	}

	private String storedRetainedEarningsCode(long business) {
		return TestBusinesses.asOwner(db, owner -> owner.query("""
				SELECT a.code FROM business b LEFT JOIN account a ON a.id = b.retained_earnings_account_id
				 WHERE b.id = ?""", (rs, row) -> rs.getString(1), business).getFirst());
	}

	/** Accounts of {@code business} that `ledger_app` sees with {@code inScope} as the current business. */
	private long countAccountsSeenFrom(long inScope, long business) {
		TestBusinesses.enter(inScope);
		try {
			return tx.execute(status -> jdbc.queryForObject("SELECT count(*) FROM account WHERE business_id = ?",
					Long.class, business));
		}
		finally {
			TestBusinesses.exit();
		}
	}

	private ResultActions onboard(String name, String adminEmail, String starterChart) throws Exception {
		return asSystemAdmin.perform(post(ADMIN).contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\": \"" + name + "\", \"admin\": " + admin(adminEmail) + ", \"starterChart\": "
					+ starterChart + "}"));
	}

	private static String starterChartPath(long business) {
		return TestBusinesses.path(business) + "/accounts/starter-chart";
	}

	private static String admin(String email) {
		return "{\"email\": \"" + email + "\", \"displayName\": \"Owner\"}";
	}

	private static long idOf(String json) {
		return ((Number) JsonPath.read(json, "$.id")).longValue();
	}

	private static Map<String, String> expected() {
		var expected = new java.util.LinkedHashMap<String, String>();
		for (var entry : StarterChart.ACCOUNTS) {
			expected.put(entry.code(), entry.subtype() == null ? null : entry.subtype().name());
		}
		return expected;
	}

}
