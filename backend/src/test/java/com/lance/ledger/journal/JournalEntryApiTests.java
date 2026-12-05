package com.lance.ledger.journal;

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
 * Integration tests for every §7.3 endpoint and each posting rule, against real PostgreSQL. Each test works in its own
 * new business, so lists and entry numbers start empty. Cross-business behavior is in {@code BusinessIsolationApiTests}.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class JournalEntryApiTests {

	private static final String PROBLEMS = "https://ledger.example/problems/";

	@Autowired
	WebApplicationContext context;

	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	JournalEntryRepository repository;

	String prefix;
	long business;
	long admin;
	String entries;
	String accountsPath;
	long cash;
	long rent;

	@BeforeEach
	void businessAndAccounts() {
		prefix = UUID.randomUUID().toString().substring(0, 8);
		business = TestBusinesses.create(jdbc);
		entries = TestBusinesses.path(business) + "/journal-entries";
		accountsPath = TestBusinesses.path(business) + "/accounts";
		admin = TestBusinesses.adminOf(jdbc, business);
		mvc = TestAuth.mvcAs(context, admin);
		TestBusinesses.enter(business);
		cash = account("1000", "ASSET");
		rent = account("5000", "EXPENSE");
	}

	@AfterEach
	void leaveBusiness() {
		TestBusinesses.exit();
	}

	// --- post --------------------------------------------------------------------------------------------------------

	@Test
	void postReturns201WithLinesAndUpdatesBalances() throws Exception {
		mvc.perform(post(entries).contentType(MediaType.APPLICATION_JSON).content("""
				{"entryDate": "2026-11-20", "description": "November office rent", "reference": "CHK 1042",
				 "lines": [
				   {"accountId": %d, "debit": "1500.00", "credit": "0.00", "memo": "rent"},
				   {"accountId": %d, "debit": "0.00", "credit": "1500.00", "memo": null}]}
				""".formatted(rent, cash)))
			.andExpect(status().isCreated())
			.andExpect(header().string("Location", matchesPattern(".*" + entries + "/\\d+$")))
			.andExpect(jsonPath("$.id").isNumber())
			.andExpect(jsonPath("$.entryNumber").isNumber())
			.andExpect(jsonPath("$.entryDate").value("2026-11-20"))
			.andExpect(jsonPath("$.description").value("November office rent"))
			.andExpect(jsonPath("$.reference").value("CHK 1042"))
			.andExpect(jsonPath("$.reversesEntryId").doesNotExist())
			.andExpect(jsonPath("$.reversedByEntryId").doesNotExist())
			.andExpect(jsonPath("$.total").value("1500.00"))
			.andExpect(jsonPath("$.createdBy").value(admin))
			.andExpect(jsonPath("$.createdByName").value("Test business admin"))
			.andExpect(jsonPath("$.createdAt").isString())
			.andExpect(jsonPath("$.lines", hasSize(2)))
			.andExpect(jsonPath("$.lines[0].lineNumber").value(1))
			.andExpect(jsonPath("$.lines[0].accountId").value(rent))
			.andExpect(jsonPath("$.lines[0].accountCode").value(prefix + "-5000"))
			.andExpect(jsonPath("$.lines[0].debit").value("1500.00"))
			.andExpect(jsonPath("$.lines[0].credit").value("0.00"))
			.andExpect(jsonPath("$.lines[0].memo").value("rent"))
			.andExpect(jsonPath("$.lines[1].credit").value("1500.00"));

		assertBalance(rent, "1500.00");
		assertBalance(cash, "-1500.00");
	}

	@Test
	void missingAmountMeansZeroAndWholeAmountsGetTwoDecimals() throws Exception {
		postEntry("""
				[{"accountId": %d, "debit": "1500"}, {"accountId": %d, "credit": "1500.0"}]
				""".formatted(rent, cash))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.lines[0].debit").value("1500.00"))
			.andExpect(jsonPath("$.lines[0].credit").value("0.00"))
			.andExpect(jsonPath("$.lines[1].credit").value("1500.00"));
	}

	@Test
	void r9EntryNumbersStartAtOneInEachBusinessAndHaveNoGaps() throws Exception {
		assertThat(entryNumber(postBalanced("10.00"))).isEqualTo(1);
		// A rejected posting does not use up a number.
		postEntry("[{\"accountId\": %d, \"debit\": \"1.00\"}, {\"accountId\": %d, \"credit\": \"2.00\"}]"
			.formatted(rent, cash)).andExpect(status().isUnprocessableContent());
		assertThat(entryNumber(postBalanced("10.00"))).isEqualTo(2);
		var reversal = mvc.perform(post(entries + "/" + idOf(postBalanced("10.00")) + "/reverse"))
			.andReturn().getResponse().getContentAsString();
		assertThat(entryNumber(reversal)).isEqualTo(4);
	}

	@Test
	void r1FewerThanTwoLinesIs422() throws Exception {
		postEntry("[]").andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "too-few-lines"));
		postEntry("[{\"accountId\": %d, \"debit\": \"10.00\"}]".formatted(rent))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "too-few-lines"));
	}

	@Test
	void r2LineWithBothOrNeitherSideIs422() throws Exception {
		postEntry("""
				[{"accountId": %d, "debit": "10.00", "credit": "10.00"},
				 {"accountId": %d, "debit": "10.00"}, {"accountId": %d, "credit": "10.00"}]
				""".formatted(rent, rent, cash))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-line"))
			.andExpect(jsonPath("$.detail").value("Line 1 must have exactly one of debit or credit greater than zero."));
		postEntry("""
				[{"accountId": %d, "debit": "10.00"}, {"accountId": %d, "credit": "10.00"},
				 {"accountId": %d, "debit": "0.00", "credit": "0.00"}]
				""".formatted(rent, cash, cash))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-line"));
	}

	@Test
	void r3BadAmountsAre400AndNeverRounded() throws Exception {
		postEntry("[{\"accountId\": %d, \"debit\": \"10.005\"}, {\"accountId\": %d, \"credit\": \"10.005\"}]"
			.formatted(rent, cash))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "validation-error"))
			.andExpect(jsonPath("$.errors[0].field").value("lines[0].debit"));
		postEntry("[{\"accountId\": %d, \"debit\": \"-10.00\"}, {\"accountId\": %d, \"credit\": \"-10.00\"}]"
			.formatted(rent, cash))
			.andExpect(status().isBadRequest());
		postEntry("[{\"accountId\": %d, \"debit\": \"100000000000000000.00\"}, {\"accountId\": %d, \"credit\": \"100000000000000000.00\"}]"
			.formatted(rent, cash))
			.andExpect(status().isBadRequest());
		postEntry("[{\"accountId\": %d, \"debit\": \"ten\"}, {\"accountId\": %d, \"credit\": \"10.00\"}]"
			.formatted(rent, cash))
			.andExpect(status().isBadRequest());
	}

	@Test
	void r4UnbalancedEntryIs422WithTotals() throws Exception {
		postEntry("[{\"accountId\": %d, \"debit\": \"1500.00\"}, {\"accountId\": %d, \"credit\": \"1400.00\"}]"
			.formatted(rent, cash))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "unbalanced-entry"))
			.andExpect(jsonPath("$.title").value("Journal entry is not balanced"))
			.andExpect(jsonPath("$.status").value(422))
			.andExpect(jsonPath("$.detail").value("Total debits (1500.00) do not equal total credits (1400.00)."))
			.andExpect(jsonPath("$.totalDebits").value("1500.00"))
			.andExpect(jsonPath("$.totalCredits").value("1400.00"));
		assertBalance(rent, "0.00");
	}

	@Test
	void r6InactiveOrUnknownAccountIs422() throws Exception {
		mvc.perform(post(accountsPath + "/" + rent + "/deactivate")).andExpect(status().isOk());
		postEntry("[{\"accountId\": %d, \"debit\": \"10.00\"}, {\"accountId\": %d, \"credit\": \"10.00\"}]"
			.formatted(rent, cash))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "inactive-account"));
		postEntry("[{\"accountId\": %d, \"debit\": \"10.00\"}, {\"accountId\": %d, \"credit\": \"10.00\"}]"
			.formatted(Long.MAX_VALUE, cash))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "unknown-account"));
	}

	@Test
	void missingHeaderFieldsAre400() throws Exception {
		mvc.perform(post(entries).contentType(MediaType.APPLICATION_JSON)
				.content("{\"description\": \" \", \"lines\": null}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[*].field").value(org.hamcrest.Matchers.containsInAnyOrder(
					"description", "entryDate", "lines")));
	}

	// --- R5: no update or delete --------------------------------------------------------------------------------------

	@Test
	void r5ThereIsNoPutOrDelete() throws Exception {
		long id = idOf(postBalanced("10.00"));
		mvc.perform(put(entries + "/" + id).contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isMethodNotAllowed());
		mvc.perform(delete(entries + "/" + id)).andExpect(status().isMethodNotAllowed());
	}

	@Test
	void r4DatabaseRejectsUnbalancedEntryDuringTheRequestNotAtCommit() {
		// Defense in depth: what the database does if a service bug let an unbalanced entry through.
		long userId = admin;
		assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
			Long entryId = jdbc.queryForObject("INSERT INTO journal_entry (business_id, entry_date, description, "
					+ "created_by) VALUES (?, ?, 'bad', ?) RETURNING id", Long.class, business,
					LocalDate.of(2026, 11, 20), userId);
			jdbc.update("INSERT INTO journal_line (business_id, entry_id, line_number, account_id, debit, credit) "
					+ "VALUES (?, ?, 1, ?, 10.00, 0.00), (?, ?, 2, ?, 0.00, 9.00)",
					business, entryId, rent, business, entryId, cash);
			repository.checkBalanceConstraintsNow();
		})).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("not balanced");
	}

	// --- get ---------------------------------------------------------------------------------------------------------

	@Test
	void getReturnsEntryWithLines() throws Exception {
		long id = idOf(postBalanced("25.50"));
		mvc.perform(get(entries + "/" + id))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(id))
			.andExpect(jsonPath("$.total").value("25.50"))
			.andExpect(jsonPath("$.lines", hasSize(2)))
			.andExpect(jsonPath("$.lines[0].accountName").value("Account " + prefix + "-5000"));
	}

	@Test
	void getUnknownIs404() throws Exception {
		mvc.perform(get(entries + "/" + Long.MAX_VALUE))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "not-found"));
	}

	// --- reverse (R8) ------------------------------------------------------------------------------------------------

	@Test
	void reverseSwapsLinesDefaultsToTodayAndNetsBalancesToZero() throws Exception {
		var original = postBalanced("1500.00");
		long id = idOf(original);
		long number = entryNumber(original);

		var reversal = mvc.perform(post(entries + "/" + id + "/reverse"))
			.andExpect(status().isCreated())
			.andExpect(header().string("Location", matchesPattern(".*" + entries + "/\\d+$")))
			.andExpect(jsonPath("$.reversesEntryId").value(id))
			.andExpect(jsonPath("$.entryDate").value(LocalDate.now().toString()))
			.andExpect(jsonPath("$.description").value("Reversal of entry #" + number + ": test entry"))
			.andExpect(jsonPath("$.lines[0].accountId").value(rent))
			.andExpect(jsonPath("$.lines[0].debit").value("0.00"))
			.andExpect(jsonPath("$.lines[0].credit").value("1500.00"))
			.andExpect(jsonPath("$.lines[1].accountId").value(cash))
			.andExpect(jsonPath("$.lines[1].debit").value("1500.00"))
			.andReturn().getResponse().getContentAsString();

		mvc.perform(get(entries + "/" + id)).andExpect(jsonPath("$.reversedByEntryId").value(idOf(reversal)));
		assertBalance(rent, "0.00");
		assertBalance(cash, "0.00");
	}

	@Test
	void reverseAcceptsDateAndDescription() throws Exception {
		long id = idOf(postBalanced("10.00"));
		mvc.perform(post(entries + "/" + id + "/reverse").contentType(MediaType.APPLICATION_JSON)
				.content("{\"entryDate\": \"2026-12-01\", \"description\": \"Wrong amount\"}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.entryDate").value("2026-12-01"))
			.andExpect(jsonPath("$.description").value("Wrong amount"));
	}

	@Test
	void r8SecondReversalIs409() throws Exception {
		long id = idOf(postBalanced("10.00"));
		mvc.perform(post(entries + "/" + id + "/reverse")).andExpect(status().isCreated());
		mvc.perform(post(entries + "/" + id + "/reverse"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "entry-already-reversed"));
		assertBalance(rent, "0.00");
	}

	@Test
	void reverseWorksAfterAccountIsDeactivated() throws Exception {
		long id = idOf(postBalanced("10.00"));
		mvc.perform(post(accountsPath + "/" + rent + "/deactivate")).andExpect(status().isOk());
		mvc.perform(post(entries + "/" + id + "/reverse")).andExpect(status().isCreated());
		assertBalance(rent, "0.00");
	}

	@Test
	void reverseUnknownIs404() throws Exception {
		mvc.perform(post(entries + "/" + Long.MAX_VALUE + "/reverse")).andExpect(status().isNotFound());
	}

	// --- list --------------------------------------------------------------------------------------------------------

	@Test
	void listFiltersByAccountDateAndText() throws Exception {
		long early = idOf(postEntry("2026-01-15", "Early " + prefix, "1.00"));
		long late = idOf(postEntry("2026-03-15", "Late " + prefix, "2.00"));

		mvc.perform(get(entries).param("accountId", String.valueOf(rent)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalElements").value(2))
			.andExpect(jsonPath("$.content[0].id").value(late))
			.andExpect(jsonPath("$.content[0].total").value("2.00"))
			.andExpect(jsonPath("$.content[1].id").value(early));

		mvc.perform(get(entries).param("accountId", String.valueOf(rent)).param("from", "2026-02-01"))
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].id").value(late));
		mvc.perform(get(entries).param("accountId", String.valueOf(rent)).param("to", "2026-01-15"))
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].id").value(early));
		mvc.perform(get(entries).param("q", "EARLY " + prefix.toUpperCase()))
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].id").value(early));
		mvc.perform(get(entries).param("accountId", String.valueOf(rent)).param("sort", "entryDate,asc"))
			.andExpect(jsonPath("$.content[0].id").value(early));
	}

	@Test
	void badListParametersAre400() throws Exception {
		mvc.perform(get(entries).param("sort", "nope"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parameter"));
		mvc.perform(get(entries).param("from", "2026-02-01").param("to", "2026-01-01"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parameter"));
		mvc.perform(get(entries).param("from", "not-a-date")).andExpect(status().isBadRequest());
		mvc.perform(get(entries).param("accountId", "x")).andExpect(status().isBadRequest());
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	/** Inserts an account in this test's business (inside a transaction, so row-level security knows the business). */
	private long account(String code, String type) {
		return tx.execute(s -> jdbc.queryForObject(
				"INSERT INTO account (business_id, code, name, type) VALUES (?, ?, ?, ?) RETURNING id", Long.class,
				business, prefix + "-" + code, "Account " + prefix + "-" + code, type));
	}

	private ResultActions postEntry(String linesJson) throws Exception {
		return mvc.perform(post(entries).contentType(MediaType.APPLICATION_JSON).content("""
				{"entryDate": "2026-11-20", "description": "test entry", "lines": %s}
				""".formatted(linesJson)));
	}

	/** Debits rent and credits cash; returns the response body. */
	private String postEntry(String date, String description, String amount) throws Exception {
		return mvc.perform(post(entries).contentType(MediaType.APPLICATION_JSON).content("""
				{"entryDate": "%s", "description": "%s", "lines": [
				  {"accountId": %d, "debit": "%s"}, {"accountId": %d, "credit": "%s"}]}
				""".formatted(date, description, rent, amount, cash, amount)))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
	}

	private String postBalanced(String amount) throws Exception {
		return postEntry("2026-11-20", "test entry", amount);
	}

	private void assertBalance(long accountId, String balance) throws Exception {
		mvc.perform(get(accountsPath + "/" + accountId)).andExpect(jsonPath("$.balance").value(balance));
	}

	private static long idOf(String json) {
		return ((Number) JsonPath.read(json, "$.id")).longValue();
	}

	private static long entryNumber(String json) {
		return ((Number) JsonPath.read(json, "$.entryNumber")).longValue();
	}

}
