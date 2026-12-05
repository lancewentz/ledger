package com.lance.ledger.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.transaction.support.TransactionTemplate;

import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.auth.TestAuth;
import com.lance.ledger.account.AccountType;
import com.lance.ledger.business.TestBusinesses;
import com.lance.ledger.journal.JournalEntryRequest;
import com.lance.ledger.journal.JournalLineRequest;
import com.lance.ledger.journal.JournalService;
import com.lance.ledger.journal.ReverseRequest;

/**
 * Phase 4 acceptance (DESIGN.md §10): the trial balance and balance sheet always balance, and reversals net to zero.
 * Each test works in its own new business, so reports contain only that test's postings. Services are called directly
 * with the business in scope and its admin authenticated, as a request would set them. A MockMvc request clears the
 * authentication when it finishes, so each test makes its MockMvc calls last.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ReportApiTests {

	private static final String PROBLEMS = "https://ledger.example/problems/";

	@Autowired
	WebApplicationContext context;

	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	JournalService journal;

	@Autowired
	ReportService reports;

	@Autowired
	TransactionTemplate tx;

	String prefix;
	long business;
	String reportsPath;
	String accountsPath;

	@BeforeEach
	void ownBusiness() {
		prefix = UUID.randomUUID().toString().substring(0, 8);
		business = TestBusinesses.create(jdbc);
		reportsPath = TestBusinesses.path(business) + "/reports";
		accountsPath = TestBusinesses.path(business) + "/accounts";
		long admin = TestBusinesses.adminOf(jdbc, business);
		mvc = TestAuth.mvcAs(context, admin);
		TestBusinesses.enter(business);
		TestAuth.authenticate(admin, false);
	}

	@AfterEach
	void leaveBusiness() {
		TestBusinesses.exit();
		TestAuth.clear();
	}

	/** One side of a posted line, kept by the test to compute expected balances independently of the app. */
	record Posting(LocalDate date, long accountId, BigDecimal debit, BigDecimal credit) {
	}

	// --- "always balances" -------------------------------------------------------------------------------------------

	@Test
	void reportsAlwaysBalanceAndMatchIndependentlyComputedBalances() {
		var random = new Random(20261123);
		var typeOf = new LinkedHashMap<Long, AccountType>();
		for (var type : AccountType.values()) {
			for (int i = 0; i < 2; i++) {
				typeOf.put(account(type.name().substring(0, 3) + i, type), type);
			}
		}
		var ids = List.copyOf(typeOf.keySet());
		var postings = new ArrayList<Posting>();

		for (int e = 0; e < 60; e++) {
			var date = LocalDate.of(2021, 1, 1).plusDays(random.nextInt(365));
			var lines = randomBalancedLines(random, ids);
			var posted = journal.post(new JournalEntryRequest(date, "random " + e, null, lines));
			lines.forEach(l -> postings.add(new Posting(date, l.accountId(), zeroIfNull(l.debit()),
					zeroIfNull(l.credit()))));

			if (random.nextInt(4) == 0) {
				var reversalDate = date.plusDays(random.nextInt(60));
				journal.reverse(posted.id(), new ReverseRequest(reversalDate, null));
				lines.forEach(l -> postings.add(new Posting(reversalDate, l.accountId(), zeroIfNull(l.credit()),
						zeroIfNull(l.debit()))));
			}
		}

		for (var asOf : List.of(LocalDate.of(2020, 12, 31), LocalDate.of(2021, 3, 31), LocalDate.of(2021, 8, 15),
				LocalDate.of(2021, 12, 31), LocalDate.of(2022, 12, 31))) {
			// December year end (the default) and no Retained Earnings account: revenue and expense rows cover the
			// calendar year of asOf, and earlier years' income is on a computed row with no account (DESIGN.md §5.5).
			var fyStart = LocalDate.of(asOf.getYear(), 1, 1);
			var expected = netDebits(postings, null, asOf);
			var currentYear = netDebits(postings, fyStart, asOf);
			var earlier = netDebits(postings, null, fyStart.minusDays(1));
			var priorNetDebit = ids.stream()
				.filter(id -> typeOf.get(id).closesAtYearEnd())
				.map(id -> earlier.getOrDefault(id, BigDecimal.ZERO))
				.reduce(BigDecimal.ZERO, BigDecimal::add);

			var tb = reports.trialBalance(asOf);
			assertThat(tb.balanced()).as("trial balance as of %s", asOf).isTrue();
			assertThat(tb.totalDebits()).isEqualTo(tb.totalCredits());
			var tbRows = new LinkedHashMap<Long, TrialBalanceRow>();
			tb.accounts().forEach(r -> tbRows.put(r.accountId(), r));
			if (priorNetDebit.signum() == 0) {
				assertThat(tbRows).doesNotContainKey(null);
			}
			else {
				var row = tbRows.get(null);
				assertThat(row.name()).isEqualTo(ReportService.RETAINED_EARNINGS_LINE);
				assertThat(new BigDecimal(row.debit()).subtract(new BigDecimal(row.credit())))
					.as("retained earnings as of %s", asOf).isEqualByComparingTo(priorNetDebit);
			}
			for (var id : ids) {
				var net = (typeOf.get(id).closesAtYearEnd() ? currentYear : expected).getOrDefault(id, BigDecimal.ZERO);
				if (net.signum() == 0) {
					assertThat(tbRows).as("zero-balance account %s as of %s", id, asOf).doesNotContainKey(id);
				}
				else {
					var row = tbRows.get(id);
					assertThat(new BigDecimal(row.debit()).subtract(new BigDecimal(row.credit())))
						.as("trial balance net for account %s as of %s", id, asOf).isEqualByComparingTo(net);
				}
			}

			var bs = reports.balanceSheet(asOf);
			assertThat(bs.balanced()).as("balance sheet as of %s", asOf).isTrue();
			assertThat(new BigDecimal(bs.retainedEarnings())).isEqualByComparingTo(priorNetDebit.negate());
			var currentIncome = ids.stream()
				.filter(id -> typeOf.get(id).closesAtYearEnd())
				.map(id -> currentYear.getOrDefault(id, BigDecimal.ZERO).negate())
				.reduce(BigDecimal.ZERO, BigDecimal::add);
			assertThat(new BigDecimal(bs.currentNetIncome())).as("current year net income as of %s", asOf)
				.isEqualByComparingTo(currentIncome);
			assertThat(new BigDecimal(bs.assets().total()))
				.isEqualByComparingTo(new BigDecimal(bs.totalLiabilitiesAndEquity()));
			var bsAmounts = amounts(bs.assets(), bs.liabilities(), bs.equity());
			for (var id : ids) {
				var type = typeOf.get(id);
				if (type == AccountType.REVENUE || type == AccountType.EXPENSE) {
					assertThat(bsAmounts).doesNotContainKey(id);
					continue;
				}
				var normal = type.balance(expected.getOrDefault(id, BigDecimal.ZERO), BigDecimal.ZERO);
				assertThat(bsAmounts.getOrDefault(id, BigDecimal.ZERO))
					.as("balance sheet amount for %s account %s as of %s", type, id, asOf)
					.isEqualByComparingTo(normal);
			}
		}

		var from = LocalDate.of(2021, 4, 1);
		var to = LocalDate.of(2021, 9, 30);
		var expected = netDebits(postings, from, to);
		var is = reports.incomeStatement(from, to);
		var isAmounts = amounts(is.revenue(), is.expenses());
		assertThat(new BigDecimal(is.revenue().total()).subtract(new BigDecimal(is.expenses().total())))
			.isEqualByComparingTo(is.netIncome());
		for (var id : ids) {
			var type = typeOf.get(id);
			if (type != AccountType.REVENUE && type != AccountType.EXPENSE) {
				assertThat(isAmounts).doesNotContainKey(id);
				continue;
			}
			var normal = type.balance(expected.getOrDefault(id, BigDecimal.ZERO), BigDecimal.ZERO);
			assertThat(isAmounts.getOrDefault(id, BigDecimal.ZERO))
				.as("income statement amount for %s account %s", type, id).isEqualByComparingTo(normal);
		}
	}

	// --- reversals net to zero ---------------------------------------------------------------------------------------

	@Test
	void reversalNetsBalancesToZeroInEveryReport() throws Exception {
		long cash = account("1000", AccountType.ASSET);
		long revenue = account("4000", AccountType.REVENUE);
		var date = LocalDate.of(2022, 5, 5);
		var posted = journal.post(new JournalEntryRequest(date, "Sale", null, List.of(
				line(cash, "250.75", null), line(revenue, null, "250.75"))));

		var tbBefore = reports.trialBalance(date);
		assertThat(tbBefore.accounts()).extracting(TrialBalanceRow::accountId).contains(cash, revenue);
		var revenueBefore = amounts(reports.incomeStatement(date, date).revenue());
		assertThat(revenueBefore.get(revenue)).isEqualByComparingTo("250.75");

		journal.reverse(posted.id(), new ReverseRequest(date.plusDays(1), null));

		var after = date.plusDays(1);
		var tbAfter = reports.trialBalance(after);
		assertThat(tbAfter.balanced()).isTrue();
		assertThat(tbAfter.accounts()).extracting(TrialBalanceRow::accountId).doesNotContain(cash, revenue);
		assertThat(amounts(reports.balanceSheet(after).assets())).doesNotContainKey(cash);
		assertThat(amounts(reports.incomeStatement(date, after).revenue())).doesNotContainKey(revenue);

		mvc.perform(get(accountsPath + "/" + cash + "/ledger"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.lines", hasSize(2)))
			.andExpect(jsonPath("$.lines[0].balance").value("250.75"))
			.andExpect(jsonPath("$.lines[1].balance").value("0.00"))
			.andExpect(jsonPath("$.closingBalance").value("0.00"));
	}

	// --- ledger ------------------------------------------------------------------------------------------------------

	@Test
	void ledgerWithoutAnEndDateStopsAtToday() throws Exception {
		long loan = account("2100", AccountType.LIABILITY);
		long cash = account("1000", AccountType.ASSET);
		var today = LocalDate.now();
		post(today.minusDays(3), cash, loan, "100.00");
		post(today.plusDays(10), cash, loan, "40.00"); // dated ahead (R12 allows up to the end of next fiscal year)

		mvc.perform(get(accountsPath + "/" + loan + "/ledger"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.from").doesNotExist())
			.andExpect(jsonPath("$.to").value(today.toString()))
			.andExpect(jsonPath("$.lines", hasSize(1)))
			.andExpect(jsonPath("$.closingBalance").value("100.00"));
	}

	@Test
	void ledgerShowsOpeningRunningAndClosingBalances() throws Exception {
		long loan = account("2100", AccountType.LIABILITY);
		long cash = account("1000", AccountType.ASSET);
		post(LocalDate.of(2023, 1, 10), cash, loan, "1000.00"); // borrow: loan +1000
		post(LocalDate.of(2023, 2, 10), loan, cash, "300.00"); // repay: loan -300
		post(LocalDate.of(2023, 3, 10), cash, loan, "50.50"); // borrow: loan +50.50
		post(LocalDate.of(2023, 4, 10), loan, cash, "100.00"); // repay: loan -100

		mvc.perform(get(accountsPath + "/" + loan + "/ledger").param("from", "2023-02-01").param("to", "2023-03-31"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.accountId").value(loan))
			.andExpect(jsonPath("$.code").value(prefix + "-2100"))
			.andExpect(jsonPath("$.type").value("LIABILITY"))
			.andExpect(jsonPath("$.from").value("2023-02-01"))
			.andExpect(jsonPath("$.to").value("2023-03-31"))
			.andExpect(jsonPath("$.generatedAt").isString())
			.andExpect(jsonPath("$.openingBalance").value("1000.00"))
			.andExpect(jsonPath("$.lines", hasSize(2)))
			.andExpect(jsonPath("$.lines[0].entryDate").value("2023-02-10"))
			.andExpect(jsonPath("$.lines[0].debit").value("300.00"))
			.andExpect(jsonPath("$.lines[0].credit").value("0.00"))
			.andExpect(jsonPath("$.lines[0].balance").value("700.00"))
			.andExpect(jsonPath("$.lines[0].entryNumber").isNumber())
			.andExpect(jsonPath("$.lines[1].balance").value("750.50"))
			.andExpect(jsonPath("$.totalDebits").value("300.00"))
			.andExpect(jsonPath("$.totalCredits").value("50.50"))
			.andExpect(jsonPath("$.closingBalance").value("750.50"));

		mvc.perform(get(accountsPath + "/" + loan + "/ledger"))
			.andExpect(jsonPath("$.openingBalance").value("0.00"))
			.andExpect(jsonPath("$.lines", hasSize(4)))
			.andExpect(jsonPath("$.closingBalance").value("650.50"));
		// The cash side runs in its own (debit) direction.
		mvc.perform(get(accountsPath + "/" + cash + "/ledger"))
			.andExpect(jsonPath("$.closingBalance").value("650.50"));
	}

	@Test
	void ledgerErrors() throws Exception {
		mvc.perform(get(accountsPath + "/" + Long.MAX_VALUE + "/ledger"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "not-found"));
		long cash = account("1000", AccountType.ASSET);
		mvc.perform(get(accountsPath + "/" + cash + "/ledger").param("from", "2023-02-01").param("to", "2023-01-01"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parameter"));
		mvc.perform(get(accountsPath + "/" + cash + "/ledger").param("from", "soon"))
			.andExpect(status().isBadRequest());
	}

	// --- report endpoints --------------------------------------------------------------------------------------------

	@Test
	void reportEndpointsReturnTheirShape() throws Exception {
		long cash = account("1000", AccountType.ASSET);
		long capital = account("3000", AccountType.EQUITY);
		long rent = account("5000", AccountType.EXPENSE);
		post(LocalDate.of(2024, 1, 2), cash, capital, "5000.00");
		post(LocalDate.of(2024, 1, 3), rent, cash, "1200.00");

		mvc.perform(get(reportsPath + "/trial-balance").param("asOf", "2024-01-31"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.asOf").value("2024-01-31"))
			.andExpect(jsonPath("$.generatedAt").isString())
			.andExpect(jsonPath("$.balanced").value(true))
			.andExpect(jsonPath("$.accounts[?(@.accountId == %d)].debit".formatted(cash)).value("3800.00"))
			.andExpect(jsonPath("$.accounts[?(@.accountId == %d)].credit".formatted(capital)).value("5000.00"));

		mvc.perform(get(reportsPath + "/balance-sheet").param("asOf", "2024-01-31"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.balanced").value(true))
			.andExpect(jsonPath("$.generatedAt").isString())
			.andExpect(jsonPath("$.assets.lines[?(@.accountId == %d)].amount".formatted(cash)).value("3800.00"))
			.andExpect(jsonPath("$.equity.lines[-1:].name").value(ReportService.NET_INCOME_LINE))
			.andExpect(jsonPath("$.currentNetIncome").isString())
			.andExpect(jsonPath("$.totalLiabilitiesAndEquity").isString());

		mvc.perform(get(reportsPath + "/income-statement").param("from", "2024-01-01").param("to", "2024-01-31"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.from").value("2024-01-01"))
			.andExpect(jsonPath("$.to").value("2024-01-31"))
			.andExpect(jsonPath("$.generatedAt").isString())
			.andExpect(jsonPath("$.expenses.lines[?(@.accountId == %d)].amount".formatted(rent)).value("1200.00"))
			.andExpect(jsonPath("$.netIncome").isString());

		mvc.perform(get(reportsPath + "/trial-balance")).andExpect(status().isOk())
			.andExpect(jsonPath("$.asOf").value(LocalDate.now().toString()));
	}

	@Test
	void badReportParametersAre400() throws Exception {
		mvc.perform(get(reportsPath + "/trial-balance").param("asOf", "yesterday")).andExpect(status().isBadRequest());
		mvc.perform(get(reportsPath + "/balance-sheet").param("asOf", "2026-02-30")).andExpect(status().isBadRequest());
		mvc.perform(get(reportsPath + "/income-statement").param("from", "2026-02-01").param("to", "2026-01-01"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parameter"));
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	private long account(String code, AccountType type) {
		return tx.execute(s -> jdbc.queryForObject(
				"INSERT INTO account (business_id, code, name, type) VALUES (?, ?, ?, ?) RETURNING id", Long.class,
				business, prefix + "-" + code, "Account " + prefix + "-" + code, type.name()));
	}

	/** Debits one account and credits another. */
	private void post(LocalDate date, long debitAccount, long creditAccount, String amount) {
		journal.post(new JournalEntryRequest(date, "test", null,
				List.of(line(debitAccount, amount, null), line(creditAccount, null, amount))));
	}

	private static JournalLineRequest line(long accountId, String debit, String credit) {
		return new JournalLineRequest(accountId, debit == null ? null : new BigDecimal(debit),
				credit == null ? null : new BigDecimal(credit), null);
	}

	/** 2–5 lines on random accounts with random amounts; the last line makes debits equal credits. */
	private static List<JournalLineRequest> randomBalancedLines(Random random, List<Long> ids) {
		while (true) {
			var lines = new ArrayList<JournalLineRequest>();
			var net = BigDecimal.ZERO;
			int count = 1 + random.nextInt(4);
			for (int i = 0; i < count; i++) {
				var amount = BigDecimal.valueOf(1 + random.nextInt(1_000_000), 2);
				var account = ids.get(random.nextInt(ids.size()));
				if (random.nextBoolean()) {
					lines.add(new JournalLineRequest(account, amount, null, null));
					net = net.add(amount);
				}
				else {
					lines.add(new JournalLineRequest(account, null, amount, null));
					net = net.subtract(amount);
				}
			}
			if (net.signum() == 0) {
				continue;
			}
			var account = ids.get(random.nextInt(ids.size()));
			lines.add(net.signum() > 0 ? new JournalLineRequest(account, null, net, null)
					: new JournalLineRequest(account, net.negate(), null, null));
			return lines;
		}
	}

	/** Debits minus credits per account for postings dated in {@code [from, to]} (null from = unbounded). */
	private static Map<Long, BigDecimal> netDebits(List<Posting> postings, LocalDate from, LocalDate to) {
		var net = new LinkedHashMap<Long, BigDecimal>();
		for (var p : postings) {
			if ((from == null || !p.date().isBefore(from)) && !p.date().isAfter(to)) {
				net.merge(p.accountId(), p.debit().subtract(p.credit()), BigDecimal::add);
			}
		}
		return net;
	}

	/** Amount per account id across report sections; the computed net-income line has no account and is skipped. */
	private static Map<Long, BigDecimal> amounts(ReportSection... sections) {
		var map = new LinkedHashMap<Long, BigDecimal>();
		for (var section : sections) {
			for (var line : section.lines()) {
				if (line.accountId() != null) {
					map.put(line.accountId(), new BigDecimal(line.amount()));
				}
			}
		}
		return map;
	}

	private static BigDecimal zeroIfNull(BigDecimal amount) {
		return amount == null ? BigDecimal.ZERO : amount;
	}

}
