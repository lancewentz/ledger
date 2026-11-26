package com.lance.ledger.business;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.oneOf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.jayway.jsonpath.JsonPath;
import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.auth.TestAuth;

/**
 * Isolation through the API (DESIGN.md §9): business A and business B each get the same chart of accounts and a posted
 * entry; then every business-scoped endpoint is called by A's admin with B's ids. Nothing of B's may be read, changed
 * or used, and an id that exists only in B behaves exactly like one that doesn't exist at all. Requests go out as A's
 * admin unless they add {@code with(asB)}.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class BusinessIsolationApiTests {

	private static final String PROBLEMS = "https://ledger.example/problems/";

	@Autowired
	WebApplicationContext context;

	MockMvc mvc;
	RequestPostProcessor asB;

	@Autowired
	JdbcTemplate jdbc;

	long a;
	long b;
	long cashA;
	long revenueA;
	long cashB;
	long revenueB;
	long entryA;
	long entryB;

	@BeforeEach
	void twoBusinessesWithTheSameCodes() throws Exception {
		a = TestBusinesses.create(jdbc);
		b = TestBusinesses.create(jdbc);
		mvc = TestAuth.mvcAs(context, TestBusinesses.adminOf(jdbc, a));
		asB = TestAuth.bearer(TestAuth.token(context, TestBusinesses.adminOf(jdbc, b)));
		cashA = createAccount(a, "1000", "ASSET", null);
		revenueA = createAccount(a, "4000", "REVENUE", null);
		cashB = createAccount(b, "1000", "ASSET", null);
		revenueB = createAccount(b, "4000", "REVENUE", null);
		entryA = idOf(postEntry(a, cashA, revenueA, "100.00").andExpect(status().isCreated()));
		entryB = idOf(postEntry(b, cashB, revenueB, "250.00").andExpect(status().isCreated()));
	}

	// --- access check (A1) -------------------------------------------------------------------------------------------

	@Test
	void anotherBusinessIsNotFoundForANonMember() throws Exception {
		for (var path : new String[] { "/accounts", "/accounts/" + cashB, "/journal-entries",
				"/journal-entries/" + entryB, "/reports/trial-balance", "/members" }) {
			mvc.perform(get(TestBusinesses.path(b) + path))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.detail").value("Business " + b + " does not exist."));
		}
		mvc.perform(post(TestBusinesses.path(b) + "/accounts").contentType(MediaType.APPLICATION_JSON)
				.content(accountJson("9000", "EXPENSE", null)))
			.andExpect(status().isNotFound());
	}

	@Test
	void unknownBusinessIs404OnEveryEndpoint() throws Exception {
		var unknown = TestBusinesses.path(Long.MAX_VALUE);
		for (var path : new String[] { "/accounts", "/accounts/1", "/accounts/1/ledger", "/journal-entries",
				"/journal-entries/1", "/reports/trial-balance", "/reports/balance-sheet",
				"/reports/income-statement" }) {
			mvc.perform(get(unknown + path))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.type").value(PROBLEMS + "not-found"))
				.andExpect(jsonPath("$.detail").value("Business " + Long.MAX_VALUE + " does not exist."));
		}
		mvc.perform(post(unknown + "/accounts").contentType(MediaType.APPLICATION_JSON)
				.content(accountJson("1000", "ASSET", null)))
			.andExpect(status().isNotFound());
	}

	@Test
	void nonNumericBusinessIdIs400() throws Exception {
		mvc.perform(get("/api/v1/businesses/abc/accounts"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parameter"));
	}

	@Test
	void businessScopeEndsWithTheRequest() throws Exception {
		mvc.perform(get(TestBusinesses.path(a) + "/accounts")).andExpect(status().isOk());

		assertThat(BusinessContext.currentOrNull()).isNull();
	}

	// --- accounts ----------------------------------------------------------------------------------------------------

	@Test
	void anotherBusinessesAccountIsNotFound() throws Exception {
		var accounts = TestBusinesses.path(a) + "/accounts/";
		expectNotFound(get(accounts + cashB));
		expectNotFound(get(accounts + cashB + "/ledger"));
		expectNotFound(put(accounts + cashB).contentType(MediaType.APPLICATION_JSON)
			.content(accountJson("1000", "ASSET", null)));
		expectNotFound(post(accounts + cashB + "/deactivate"));
		expectNotFound(post(accounts + cashB + "/activate"));

		// B's account is untouched.
		mvc.perform(get(TestBusinesses.path(b) + "/accounts/" + cashB).with(asB))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.active").value(true))
			.andExpect(jsonPath("$.balance").value("250.00"));
	}

	@Test
	void accountListAndBalancesCoverOnlyTheOwnBusiness() throws Exception {
		mvc.perform(get(TestBusinesses.path(a) + "/accounts"))
			.andExpect(jsonPath("$.totalElements").value(2))
			.andExpect(jsonPath("$.content[*].id", everyItem(oneOf((int) cashA, (int) revenueA))));
		mvc.perform(get(TestBusinesses.path(a) + "/accounts/" + cashA))
			.andExpect(jsonPath("$.balance").value("100.00"));
		mvc.perform(get(TestBusinesses.path(a) + "/accounts/" + cashA + "/ledger"))
			.andExpect(jsonPath("$.lines", hasSize(1)))
			.andExpect(jsonPath("$.closingBalance").value("100.00"));
	}

	@Test
	void parentFromAnotherBusinessIsRejectedLikeAnUnknownParent() throws Exception {
		mvc.perform(post(TestBusinesses.path(a) + "/accounts").contentType(MediaType.APPLICATION_JSON)
				.content(accountJson("1010", "ASSET", cashB)))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parent"))
			.andExpect(jsonPath("$.detail").value("Parent account " + cashB + " does not exist."));
		mvc.perform(put(TestBusinesses.path(a) + "/accounts/" + revenueA).contentType(MediaType.APPLICATION_JSON)
				.content(accountJson("4000", "REVENUE", revenueB)))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parent"));
	}

	@Test
	void duplicateCodeIsCheckedWithinTheBusinessOnly() throws Exception {
		mvc.perform(post(TestBusinesses.path(a) + "/accounts").contentType(MediaType.APPLICATION_JSON)
				.content(accountJson("1000", "ASSET", null)))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "duplicate-account-code"));
		// Setup already created 1000 in both businesses; a new code is free in each, independently.
		createAccount(a, "1500", "ASSET", null);
		createAccount(b, "1500", "ASSET", null);
	}

	// --- journal entries ---------------------------------------------------------------------------------------------

	@Test
	void entryCannotPostToAnotherBusinessesAccount() throws Exception {
		postEntry(a, cashA, revenueB, "10.00")
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "unknown-account"))
			.andExpect(jsonPath("$.detail").value(
					"Line 2 posts to account " + revenueB + ", which does not exist."));
	}

	@Test
	void anotherBusinessesEntryIsNotFound() throws Exception {
		var entries = TestBusinesses.path(a) + "/journal-entries/";
		expectNotFound(get(entries + entryB));
		expectNotFound(post(entries + entryB + "/reverse"));

		mvc.perform(get(TestBusinesses.path(b) + "/journal-entries/" + entryB).with(asB))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.reversedByEntryId").doesNotExist());
	}

	@Test
	void entryListCoversOnlyTheOwnBusiness() throws Exception {
		var entries = TestBusinesses.path(a) + "/journal-entries";
		mvc.perform(get(entries))
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].id").value(entryA));
		mvc.perform(get(entries).param("accountId", String.valueOf(cashB)))
			.andExpect(jsonPath("$.totalElements").value(0));
	}

	@Test
	void entryNumbersCountSeparatelyPerBusiness() throws Exception {
		mvc.perform(get(TestBusinesses.path(a) + "/journal-entries/" + entryA))
			.andExpect(jsonPath("$.entryNumber").value(1));
		mvc.perform(get(TestBusinesses.path(b) + "/journal-entries/" + entryB).with(asB))
			.andExpect(jsonPath("$.entryNumber").value(1));
		postEntry(a, cashA, revenueA, "1.00").andExpect(jsonPath("$.entryNumber").value(2));
		postEntry(b, cashB, revenueB, "1.00").andExpect(jsonPath("$.entryNumber").value(2));
	}

	// --- reports -----------------------------------------------------------------------------------------------------

	@Test
	void reportsCoverOnlyTheOwnBusiness() throws Exception {
		var reports = TestBusinesses.path(a) + "/reports";
		mvc.perform(get(reports + "/trial-balance").param("asOf", "2026-12-31"))
			.andExpect(jsonPath("$.accounts", hasSize(2)))
			.andExpect(jsonPath("$.accounts[*].accountId", everyItem(not(oneOf((int) cashB, (int) revenueB)))))
			.andExpect(jsonPath("$.totalDebits").value("100.00"))
			.andExpect(jsonPath("$.balanced").value(true));
		mvc.perform(get(reports + "/balance-sheet").param("asOf", "2026-12-31"))
			.andExpect(jsonPath("$.assets.total").value("100.00"))
			.andExpect(jsonPath("$.currentNetIncome").value("100.00"))
			.andExpect(jsonPath("$.balanced").value(true));
		mvc.perform(get(reports + "/income-statement").param("to", "2026-12-31"))
			.andExpect(jsonPath("$.revenue.total").value("100.00"))
			.andExpect(jsonPath("$.netIncome").value("100.00"));
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	private void expectNotFound(MockHttpServletRequestBuilder request) throws Exception {
		mvc.perform(request)
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "not-found"));
	}

	private static String accountJson(String code, String type, Long parentId) {
		return """
				{"code": "%s", "name": "Account %s", "type": "%s", "parentId": %s}
				""".formatted(code, code, type, parentId);
	}

	private long createAccount(long business, String code, String type, Long parentId) throws Exception {
		return idOf(mvc.perform(as(business, post(TestBusinesses.path(business) + "/accounts")
				.contentType(MediaType.APPLICATION_JSON).content(accountJson(code, type, parentId))))
			.andExpect(status().isCreated()));
	}

	/** Sends the request as the admin of {@code business}: B's admin for b, A's (the default) otherwise. */
	private MockHttpServletRequestBuilder as(long business, MockHttpServletRequestBuilder request) {
		return business == b ? request.with(asB) : request;
	}

	/** Debits one account and credits another in {@code business}. */
	private ResultActions postEntry(long business, long debitAccount, long creditAccount, String amount)
			throws Exception {
		return mvc.perform(as(business, post(TestBusinesses.path(business) + "/journal-entries")
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"entryDate": "2026-11-20", "description": "Isolation test", "lines": [
						  {"accountId": %d, "debit": "%s"}, {"accountId": %d, "credit": "%s"}]}
						""".formatted(debitAccount, amount, creditAccount, amount))));
	}

	private static long idOf(ResultActions result) throws Exception {
		return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
	}

}
