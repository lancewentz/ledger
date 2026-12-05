package com.lance.ledger.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;
import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.auth.TestAuth;
import com.lance.ledger.business.TestBusinesses;

/**
 * Integration tests for every §7.2 endpoint except the ledger, against real PostgreSQL. Each test works in its own new
 * business; codes also keep a random prefix so searches stay specific. Cross-business behavior is in
 * {@code BusinessIsolationApiTests}.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AccountApiTests {

	private static final String PROBLEMS = "https://ledger.example/problems/";

	@Autowired
	WebApplicationContext context;

	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	TransactionTemplate tx;

	String prefix;
	long business;
	String accounts;

	@BeforeEach
	void ownBusiness() {
		prefix = UUID.randomUUID().toString().substring(0, 8);
		business = TestBusinesses.create(jdbc);
		accounts = TestBusinesses.path(business) + "/accounts";
		mvc = TestAuth.mvcAs(context, TestBusinesses.adminOf(jdbc, business));
		TestBusinesses.enter(business);
	}

	@AfterEach
	void leaveBusiness() {
		TestBusinesses.exit();
	}

	// --- create ------------------------------------------------------------------------------------------------------

	@Test
	void createReturns201WithLocationAndZeroBalance() throws Exception {
		mvc.perform(post(accounts).contentType(MediaType.APPLICATION_JSON)
				.content(body(prefix + "-5400", "  Advertising Expense ", "EXPENSE", "Ads", null)))
			.andExpect(status().isCreated())
			.andExpect(header().string("Location", matchesPattern(".*" + accounts + "/\\d+$")))
			.andExpect(jsonPath("$.id").isNumber())
			.andExpect(jsonPath("$.code").value(prefix + "-5400"))
			.andExpect(jsonPath("$.name").value("Advertising Expense"))
			.andExpect(jsonPath("$.type").value("EXPENSE"))
			.andExpect(jsonPath("$.description").value("Ads"))
			.andExpect(jsonPath("$.parentId").doesNotExist())
			.andExpect(jsonPath("$.active").value(true))
			.andExpect(jsonPath("$.hasPostings").value(false))
			.andExpect(jsonPath("$.balance").value("0.00"))
			.andExpect(jsonPath("$.createdAt").isString())
			.andExpect(jsonPath("$.updatedAt").isString());
	}

	@Test
	void locationHeaderPointsAtTheNewAccount() throws Exception {
		var result = createRaw(prefix + "-1", "Cash", "ASSET", null).andReturn();
		long id = idOf(result.getResponse().getContentAsString());
		var location = result.getResponse().getHeader("Location");
		assertThat(location).endsWith(accounts + "/" + id);

		mvc.perform(get(location)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
	}

	@Test
	void duplicateCodeReturns409() throws Exception {
		create(prefix + "-1", "Cash", "ASSET", null);

		createRaw(prefix + "-1", "Other", "ASSET", null)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "duplicate-account-code"))
			.andExpect(jsonPath("$.status").value(409));
	}

	@Test
	void invalidFieldsReturn400WithErrorsArray() throws Exception {
		mvc.perform(post(accounts).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"code": "has space", "name": "", "type": null, "description": "%s"}
						""".formatted("x".repeat(501))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "validation-error"))
			.andExpect(jsonPath("$.title").value("Validation failed"))
			.andExpect(jsonPath("$.errors", hasSize(4)))
			.andExpect(jsonPath("$.errors[0].field").value("code"))
			.andExpect(jsonPath("$.errors[1].field").value("description"))
			.andExpect(jsonPath("$.errors[2].field").value("name"))
			.andExpect(jsonPath("$.errors[3].field").value("type"));
	}

	@Test
	void unknownTypeOrMalformedJsonReturns400() throws Exception {
		createRaw(prefix + "-1", "Cash", "CASH", null).andExpect(status().isBadRequest());
		mvc.perform(post(accounts).contentType(MediaType.APPLICATION_JSON).content("{not json"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.status").value(400));
	}

	@Test
	void createWithParentOfSameType() throws Exception {
		long parent = create(prefix + "-1000", "Current Assets", "ASSET", null);

		createRaw(prefix + "-1010", "Petty Cash", "ASSET", parent)
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.parentId").value(parent));
	}

	@Test
	void parentMustExistAndHaveSameType() throws Exception {
		long revenue = create(prefix + "-4000", "Sales", "REVENUE", null);

		createRaw(prefix + "-1", "Cash", "ASSET", revenue)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parent"));
		createRaw(prefix + "-2", "Cash", "ASSET", Long.MAX_VALUE)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parent"));
	}

	// --- get ---------------------------------------------------------------------------------------------------------

	@Test
	void getUnknownAccountReturns404ProblemDetail() throws Exception {
		mvc.perform(get(accounts + "/" + Long.MAX_VALUE))
			.andExpect(status().isNotFound())
			.andExpect(header().string("Content-Type", "application/problem+json"))
			.andExpect(jsonPath("$.type").value(PROBLEMS + "not-found"))
			.andExpect(jsonPath("$.status").value(404));
	}

	@Test
	void nonNumericIdReturns400() throws Exception {
		mvc.perform(get(accounts + "/abc")).andExpect(status().isBadRequest());
	}

	@Test
	void balanceIsInTheNormalDirectionForEachSide() throws Exception {
		long cash = create(prefix + "-1000", "Cash", "ASSET", null);
		long revenue = create(prefix + "-4000", "Sales", "REVENUE", null);
		postEntry(cash, revenue, "1500.00");
		postEntry(revenue, cash, "250.25");

		mvc.perform(get(accounts + "/" + cash))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.hasPostings").value(true))
			.andExpect(jsonPath("$.balance").value("1249.75"));
		mvc.perform(get(accounts + "/" + revenue))
			.andExpect(jsonPath("$.balance").value("1249.75"));
	}

	// --- update ------------------------------------------------------------------------------------------------------

	@Test
	void updateReplacesAllFieldsWhenNoPostings() throws Exception {
		long id = create(prefix + "-1", "Cash", "ASSET", null);
		long parent = create(prefix + "-2", "Liabilities", "LIABILITY", null);

		mvc.perform(put(accounts + "/" + id).contentType(MediaType.APPLICATION_JSON)
				.content(body(prefix + "-3", "Credit Card", "LIABILITY", "Visa", parent)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.code").value(prefix + "-3"))
			.andExpect(jsonPath("$.name").value("Credit Card"))
			.andExpect(jsonPath("$.type").value("LIABILITY"))
			.andExpect(jsonPath("$.description").value("Visa"))
			.andExpect(jsonPath("$.parentId").value(parent));
	}

	@Test
	void codeAndTypeAreLockedOnceAccountHasPostings() throws Exception {
		long cash = create(prefix + "-1000", "Cash", "ASSET", null);
		long revenue = create(prefix + "-4000", "Sales", "REVENUE", null);
		postEntry(cash, revenue, "10.00");

		putAccount(cash, body(prefix + "-1001", "Cash", "ASSET", null, null))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "account-locked"));
		putAccount(cash, body(prefix + "-1000", "Cash", "EXPENSE", null, null))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "account-locked"));

		// Name, description and parent stay editable.
		putAccount(cash, body(prefix + "-1000", "Cash at Bank", "ASSET", "Main account", null))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Cash at Bank"))
			.andExpect(jsonPath("$.balance").value("10.00"));
	}

	@Test
	void subtypeIsOptionalAndMustFitTheType() throws Exception {
		mvc.perform(post(accounts).contentType(MediaType.APPLICATION_JSON)
				.content(withSubtype(body(prefix + "-1000", "Operating account", "ASSET", null, null), "CASH")))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.subtype").value("CASH"));
		long draws = create(prefix + "-3100", "Owner's Draws", "EQUITY", null);
		mvc.perform(get(accounts + "/" + draws)).andExpect(jsonPath("$.subtype").doesNotExist());

		putAccount(draws, withSubtype(body(prefix + "-3100", "Owner's Draws", "EQUITY", null, null), "CASH"))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-subtype"));
		putAccount(draws, withSubtype(body(prefix + "-3100", "Owner's Draws", "EQUITY", null, null), "DRAWS"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.subtype").value("DRAWS"));
		mvc.perform(get(accounts).param("q", prefix + "-3100"))
			.andExpect(jsonPath("$.content[0].subtype").value("DRAWS"));

		// PUT replaces every field: leaving the subtype out clears it.
		putAccount(draws, body(prefix + "-3100", "Owner's Draws", "EQUITY", null, null))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.subtype").doesNotExist());
		putAccount(draws, withSubtype(body(prefix + "-3100", "Owner's Draws", "EQUITY", null, null), "SAVINGS"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void subtypeCanChangeOnceTheAccountHasPostingsButStillFitsTheType() throws Exception {
		long cash = create(prefix + "-1000", "Till", "ASSET", null);
		long revenue = create(prefix + "-4000", "Sales", "REVENUE", null);
		postEntry(cash, revenue, "10.00");

		putAccount(cash, withSubtype(body(prefix + "-1000", "Till", "ASSET", null, null), "CASH"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.subtype").value("CASH"));
		putAccount(revenue, withSubtype(body(prefix + "-4000", "Sales", "REVENUE", null, null), "DRAWS"))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-subtype"));
	}

	@Test
	void theDatabaseRejectsASubtypeThatDoesNotFitTheType() throws Exception {
		long sales = create(prefix + "-4000", "Sales", "REVENUE", null);

		assertThatThrownBy(() -> tx.executeWithoutResult(
				s -> jdbc.update("UPDATE account SET subtype = 'CASH' WHERE id = ? AND business_id = ?", sales, business)))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("account_subtype_matches_type");
	}

	@Test
	void updateToAnotherAccountsCodeReturns409() throws Exception {
		create(prefix + "-1", "Cash", "ASSET", null);
		long other = create(prefix + "-2", "Bank", "ASSET", null);

		putAccount(other, body(prefix + "-1", "Bank", "ASSET", null, null)).andExpect(status().isConflict());
	}

	@Test
	void updateRejectsParentCycles() throws Exception {
		long a = create(prefix + "-A", "A", "ASSET", null);
		long b = create(prefix + "-B", "B", "ASSET", a);
		long c = create(prefix + "-C", "C", "ASSET", b);

		putAccount(a, body(prefix + "-A", "A", "ASSET", null, a))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parent"));
		putAccount(a, body(prefix + "-A", "A", "ASSET", null, c))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parent"));
	}

	@Test
	void typeCannotChangeAwayFromChildrensType() throws Exception {
		long parent = create(prefix + "-1", "Assets", "ASSET", null);
		create(prefix + "-2", "Cash", "ASSET", parent);

		putAccount(parent, body(prefix + "-1", "Assets", "EXPENSE", null, null))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parent"));
	}

	@Test
	void updateUnknownAccountReturns404() throws Exception {
		putAccount(Long.MAX_VALUE, body(prefix + "-1", "X", "ASSET", null, null)).andExpect(status().isNotFound());
	}

	// --- activate / deactivate / delete ------------------------------------------------------------------------------

	@Test
	void deactivateAndReactivate() throws Exception {
		long id = create(prefix + "-1", "Cash", "ASSET", null);

		mvc.perform(post(accounts + "/" + id + "/deactivate"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.active").value(false));
		mvc.perform(get(accounts + "/" + id)).andExpect(jsonPath("$.active").value(false));
		mvc.perform(post(accounts + "/" + id + "/deactivate")).andExpect(jsonPath("$.active").value(false));

		mvc.perform(post(accounts + "/" + id + "/activate"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.active").value(true));
	}

	@Test
	void activateUnknownAccountReturns404() throws Exception {
		mvc.perform(post(accounts + "/" + Long.MAX_VALUE + "/activate")).andExpect(status().isNotFound());
		mvc.perform(post(accounts + "/" + Long.MAX_VALUE + "/deactivate")).andExpect(status().isNotFound());
	}

	@Test
	void thereIsNoDelete() throws Exception {
		long id = create(prefix + "-1", "Cash", "ASSET", null);

		mvc.perform(delete(accounts + "/" + id)).andExpect(status().isMethodNotAllowed());
		mvc.perform(get(accounts + "/" + id)).andExpect(status().isOk());
	}

	// --- list --------------------------------------------------------------------------------------------------------

	@Test
	void listIsSortedByCodeAndPaginated() throws Exception {
		create(prefix + "-3", "Gamma", "ASSET", null);
		create(prefix + "-1", "Alpha", "ASSET", null);
		create(prefix + "-2", "Beta", "ASSET", null);

		mvc.perform(get(accounts).param("q", prefix).param("size", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.content", hasSize(2)))
			.andExpect(jsonPath("$.content[0].code").value(prefix + "-1"))
			.andExpect(jsonPath("$.content[1].code").value(prefix + "-2"))
			.andExpect(jsonPath("$.content[0].balance").doesNotExist())
			.andExpect(jsonPath("$.page").value(0))
			.andExpect(jsonPath("$.size").value(2))
			.andExpect(jsonPath("$.totalElements").value(3))
			.andExpect(jsonPath("$.totalPages").value(2));

		mvc.perform(get(accounts).param("q", prefix).param("sort", "name,desc"))
			.andExpect(jsonPath("$.content[0].name").value("Gamma"));
	}

	@Test
	void listFiltersByTypeActiveAndSearch() throws Exception {
		create(prefix + "-1000", "Cash", "ASSET", null);
		long inactive = create(prefix + "-1500", "Old Equipment", "ASSET", null);
		create(prefix + "-5000", "Rent Expense", "EXPENSE", null);
		mvc.perform(post(accounts + "/" + inactive + "/deactivate")).andExpect(status().isOk());

		mvc.perform(get(accounts).param("q", prefix).param("type", "ASSET"))
			.andExpect(jsonPath("$.totalElements").value(2));
		mvc.perform(get(accounts).param("q", prefix).param("type", "ASSET").param("active", "true"))
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].code").value(prefix + "-1000"));
		mvc.perform(get(accounts).param("q", prefix).param("active", "false"))
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].active").value(false));
		mvc.perform(get(accounts).param("q", prefix.toUpperCase() + "-5000"))
			.andExpect(jsonPath("$.totalElements").value(1));
	}

	@Test
	void searchMatchesNameCaseInsensitivelyAndTreatsWildcardsLiterally() throws Exception {
		create(prefix + "-1", "Unique " + prefix + " Name", "ASSET", null);
		create(prefix + "-2", "100% " + prefix, "ASSET", null);

		mvc.perform(get(accounts).param("q", "UNIQUE " + prefix.toUpperCase()))
			.andExpect(jsonPath("$.totalElements").value(1));
		mvc.perform(get(accounts).param("q", "100% " + prefix))
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].code").value(prefix + "-2"));
		mvc.perform(get(accounts).param("q", "%" + prefix.substring(0, 4) + "_" + prefix.substring(5)))
			.andExpect(jsonPath("$.totalElements").value(0));
	}

	@Test
	void badListParametersReturn400() throws Exception {
		mvc.perform(get(accounts).param("type", "CASH")).andExpect(status().isBadRequest());
		mvc.perform(get(accounts).param("active", "maybe")).andExpect(status().isBadRequest());
		mvc.perform(get(accounts).param("sort", "nope"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parameter"));
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	private static String body(String code, String name, String type, String description, Long parentId) {
		return """
				{"code": %s, "name": %s, "type": %s, "description": %s, "parentId": %s}
				""".formatted(json(code), json(name), json(type), json(description), parentId);
	}

	/** {@link #body} with a {@code subtype} field added. */
	private static String withSubtype(String body, String subtype) {
		return body.replaceFirst("\\{", "{\"subtype\": " + json(subtype) + ", ");
	}

	private static String json(String s) {
		return s == null ? "null" : "\"" + s + "\"";
	}

	private ResultActions createRaw(String code, String name, String type, Long parentId) throws Exception {
		return mvc.perform(post(accounts).contentType(MediaType.APPLICATION_JSON)
				.content(body(code, name, type, null, parentId)));
	}

	private long create(String code, String name, String type, Long parentId) throws Exception {
		var json = createRaw(code, name, type, parentId).andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		return idOf(json);
	}

	private ResultActions putAccount(long id, String json) throws Exception {
		return mvc.perform(put(accounts + "/" + id).contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private static long idOf(String json) {
		return ((Number) JsonPath.read(json, "$.id")).longValue();
	}

	/**
	 * Posts a balanced two-line entry with raw SQL in this test's business, in one transaction so the deferred balance
	 * trigger sees both lines (and so row-level security knows the business).
	 */
	private void postEntry(long debitAccount, long creditAccount, String amount) {
		var value = new BigDecimal(amount);
		tx.executeWithoutResult(s -> {
			long userId = TestBusinesses.adminOf(jdbc, business);
			Long entryId = jdbc.queryForObject("INSERT INTO journal_entry (business_id, entry_date, description, "
					+ "created_by) VALUES (?, ?, 'test', ?) RETURNING id", Long.class, business,
					LocalDate.of(2026, 11, 20), userId);
			jdbc.update("INSERT INTO journal_line (business_id, entry_id, line_number, account_id, debit, credit) "
					+ "VALUES (?, ?, 1, ?, ?, 0.00), (?, ?, 2, ?, 0.00, ?)",
					business, entryId, debitAccount, value, business, entryId, creditAccount, value);
		});
	}

}
