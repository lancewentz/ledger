package com.lance.ledger.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.account.AccountType;
import com.lance.ledger.auth.TestAuth;
import com.lance.ledger.business.TestBusinesses;
import com.lance.ledger.journal.JournalEntryRequest;
import com.lance.ledger.journal.JournalLineRequest;
import com.lance.ledger.journal.JournalService;

/**
 * Phase 9 acceptance (DESIGN.md §5.5, §10): over several fiscal years the balance sheet and trial balance still
 * balance, prior years' income is in retained earnings and only the current year's is current net income. Covered for
 * a June and a December year end, with and without a Retained Earnings account, and with a direct posting to it.
 * <p>
 * The books (all in one business):
 * <pre>
 *   2020-08-01  owner invests 10,000      FY2021 (June)   FY2020 (December)
 *   2020-09-01  sales 4,000               FY2021          FY2020
 *   2021-03-01  rent 1,000                FY2021          FY2021
 *   2021-07-15  sales 2,500               FY2022          FY2021
 *   2021-08-01  rent 700                  FY2022          FY2021
 *   2022-02-01  300 straight to RE        FY2022          FY2022
 *   2022-09-01  sales 1,000               FY2023          FY2022
 * </pre>
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class YearEndReportTests {

	@Autowired
	WebApplicationContext context;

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
	long admin;
	long cash;
	long capital;
	long retained;
	long sales;
	long rent;

	@BeforeEach
	void books() {
		prefix = UUID.randomUUID().toString().substring(0, 8);
		business = TestBusinesses.create(jdbc);
		admin = TestBusinesses.adminOf(jdbc, business);
		TestBusinesses.enter(business);
		TestAuth.authenticate(admin, false);

		cash = account("1000", AccountType.ASSET);
		capital = account("3000", AccountType.EQUITY);
		retained = account("3900", AccountType.EQUITY);
		sales = account("4000", AccountType.REVENUE);
		rent = account("5000", AccountType.EXPENSE);

		post("2020-08-01", cash, capital, "10000.00");
		post("2020-09-01", cash, sales, "4000.00");
		post("2021-03-01", rent, cash, "1000.00");
		post("2021-07-15", cash, sales, "2500.00");
		post("2021-08-01", rent, cash, "700.00");
		post("2022-02-01", cash, retained, "300.00");
		post("2022-09-01", cash, sales, "1000.00");
	}

	@AfterEach
	void leave() {
		TestBusinesses.exit();
		TestAuth.clear();
	}

	@Test
	void juneYearEndWithARetainedEarningsAccount() {
		settings(6, retained);

		// End of FY2021: nothing earlier, all of FY2021's income (4000 - 1000) is current.
		expect("2021-06-30", "0.00", "3000.00", "4000.00");
		// First day of FY2022: FY2021's income moves into retained earnings.
		expect("2021-07-01", "3000.00", "0.00", "0.00");
		// End of FY2022: the direct posting of 300 adds to it; FY2022 earned 2500 - 700.
		expect("2022-06-30", "3300.00", "1800.00", "2500.00");
		// FY2023: both earlier years are retained.
		expect("2022-12-31", "5100.00", "1000.00", "1000.00");

		var bs = reports.balanceSheet(LocalDate.parse("2022-12-31"));
		assertThat(bs.equity().lines()).extracting(ReportLine::accountId, ReportLine::name, ReportLine::amount)
			.containsExactly(tuple(capital, "Account " + prefix + "-3000", "10000.00"),
					tuple(retained, "Account " + prefix + "-3900", "5100.00"),
					tuple(null, ReportService.NET_INCOME_LINE, "1000.00"));
	}

	@Test
	void juneYearEndWithoutARetainedEarningsAccount() {
		settings(6, null);

		expect("2021-07-01", "3000.00", "0.00", "0.00");
		expect("2022-12-31", "4800.00", "1000.00", "1000.00");

		// The 3900 account is an ordinary equity account now, beside a computed line for earlier years' income.
		var bs = reports.balanceSheet(LocalDate.parse("2022-12-31"));
		assertThat(bs.equity().lines()).extracting(ReportLine::name, ReportLine::amount).containsExactly(
				tuple("Account " + prefix + "-3000", "10000.00"),
				tuple("Account " + prefix + "-3900", "300.00"),
				tuple(ReportService.RETAINED_EARNINGS_LINE, "4800.00"),
				tuple(ReportService.NET_INCOME_LINE, "1000.00"));
		var tb = reports.trialBalance(LocalDate.parse("2022-12-31"));
		assertThat(tb.accounts()).filteredOn(r -> r.accountId() == null).singleElement()
			.extracting(TrialBalanceRow::name, TrialBalanceRow::credit)
			.containsExactly(ReportService.RETAINED_EARNINGS_LINE, "4800.00");
	}

	@Test
	void decemberYearEnd() {
		settings(12, retained);

		// FY2020 earned 4000; FY2021 earned -1000 + 2500 - 700.
		expect("2020-12-31", "0.00", "4000.00", "4000.00");
		expect("2021-12-31", "4000.00", "800.00", "2500.00");
		expect("2022-12-31", "5100.00", "1000.00", "1000.00");
	}

	@Test
	void drawsCloseIntoRetainedEarningsAtEachYearEnd() {
		settings(12, retained);
		long draws = account("3100", AccountType.EQUITY);
		post("2020-10-01", draws, cash, "600.00"); // FY2020
		post("2021-05-01", draws, cash, "250.00"); // FY2021
		post("2022-04-01", draws, cash, "100.00"); // FY2022

		// An ordinary equity account keeps every year's draws.
		assertThat(equityLine("2022-12-31", draws)).isEqualTo("-950.00");
		expect("2022-12-31", "5100.00", "1000.00", "1000.00");

		subtype(draws, "DRAWS");
		// Marked as draws, it shows the current year's only; earlier years' come off retained earnings.
		expect("2020-12-31", "0.00", "4000.00", "4000.00");
		assertThat(equityLine("2020-12-31", draws)).isEqualTo("-600.00");
		expect("2021-12-31", "3400.00", "800.00", "2500.00");
		assertThat(equityLine("2021-12-31", draws)).isEqualTo("-250.00");
		expect("2022-12-31", "4250.00", "1000.00", "1000.00");
		assertThat(equityLine("2022-12-31", draws)).isEqualTo("-100.00");
		// First day of a year with no draws yet: the row is gone, all of them are retained.
		expect("2023-01-01", "5150.00", "0.00", "0.00");
		assertThat(equityLine("2023-01-01", draws)).isNull();

		// Without a Retained Earnings account the computed line takes them: 4800 income - 850 draws before FY2022.
		settings(12, null);
		var bs = reports.balanceSheet(LocalDate.parse("2022-12-31"));
		assertThat(bs.balanced()).isTrue();
		assertThat(bs.retainedEarnings()).isEqualTo("3950.00");
		assertThat(equityLine("2022-12-31", draws)).isEqualTo("-100.00");
	}

	@Test
	void changingTheYearEndMonthResplitsPastReportsButNotTheirTotals() {
		settings(12, retained);
		var december = reports.balanceSheet(LocalDate.parse("2021-12-31"));
		settings(6, retained);
		var june = reports.balanceSheet(LocalDate.parse("2021-12-31"));

		assertThat(december.retainedEarnings()).isEqualTo("4000.00");
		assertThat(june.retainedEarnings()).isEqualTo("3000.00");
		assertThat(june.equity().total()).isEqualTo(december.equity().total());
		assertThat(june.totalLiabilitiesAndEquity()).isEqualTo(december.totalLiabilitiesAndEquity());
	}

	@Test
	void theApiReturnsTheNewFields() throws Exception {
		settings(6, retained);
		TestAuth.clear(); // MockMvc authenticates each request itself
		MockMvc mvc = TestAuth.mvcAs(context, admin);
		var reportsPath = TestBusinesses.path(business) + "/reports";

		mvc.perform(get(reportsPath + "/balance-sheet").param("asOf", "2022-06-30"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.retainedEarnings").value("3300.00"))
			.andExpect(jsonPath("$.currentNetIncome").value("1800.00"))
			.andExpect(jsonPath("$.equity.lines[-1:].name").value(ReportService.NET_INCOME_LINE))
			.andExpect(jsonPath("$.balanced").value(true));
		mvc.perform(get(reportsPath + "/trial-balance").param("asOf", "2022-06-30"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.accounts[?(@.accountId == %d)].credit".formatted(retained)).value("3300.00"))
			.andExpect(jsonPath("$.accounts[?(@.accountId == %d)].credit".formatted(sales)).value("2500.00"))
			.andExpect(jsonPath("$.balanced").value(true));
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	/**
	 * Both reports balance as of {@code asOf}; the Retained Earnings line, current net income and the revenue row on
	 * the trial balance (current fiscal year only) have the expected amounts.
	 */
	private void expect(String asOf, String retainedEarnings, String currentNetIncome, String salesThisYear) {
		var date = LocalDate.parse(asOf);
		var bs = reports.balanceSheet(date);
		assertThat(bs.balanced()).as("balance sheet as of %s", asOf).isTrue();
		assertThat(bs.retainedEarnings()).as("retained earnings as of %s", asOf).isEqualTo(retainedEarnings);
		assertThat(bs.currentNetIncome()).as("current net income as of %s", asOf).isEqualTo(currentNetIncome);
		var lines = bs.equity().lines().stream().map(ReportLine::amount).map(BigDecimal::new)
			.reduce(BigDecimal.ZERO, BigDecimal::add);
		assertThat(lines).as("equity lines add up to the equity total").isEqualByComparingTo(bs.equity().total());

		var tb = reports.trialBalance(date);
		assertThat(tb.balanced()).as("trial balance as of %s", asOf).isTrue();
		var salesRow = tb.accounts().stream().filter(r -> Long.valueOf(sales).equals(r.accountId())).findFirst();
		assertThat(salesRow.map(TrialBalanceRow::credit).orElse("0.00")).as("sales as of %s", asOf)
			.isEqualTo(salesThisYear);
	}

	private void settings(int month, Long retainedEarnings) {
		jdbc.update("UPDATE business SET fiscal_year_end_month = ?, retained_earnings_account_id = ? WHERE id = ?",
				month, retainedEarnings, business);
	}

	/** The account's amount on the balance sheet's equity section, or null when it isn't listed. */
	private String equityLine(String asOf, long accountId) {
		return reports.balanceSheet(LocalDate.parse(asOf)).equity().lines().stream()
			.filter(l -> Long.valueOf(accountId).equals(l.accountId())).map(ReportLine::amount).findFirst()
			.orElse(null);
	}

	private void subtype(long accountId, String subtype) {
		tx.execute(s -> jdbc.update("UPDATE account SET subtype = ? WHERE id = ? AND business_id = ?", subtype,
				accountId, business));
	}

	private long account(String code, AccountType type) {
		return tx.execute(s -> jdbc.queryForObject(
				"INSERT INTO account (business_id, code, name, type) VALUES (?, ?, ?, ?) RETURNING id", Long.class,
				business, prefix + "-" + code, "Account " + prefix + "-" + code, type.name()));
	}

	private void post(String date, long debitAccount, long creditAccount, String amount) {
		journal.post(new JournalEntryRequest(LocalDate.parse(date), "test", null, List.of(
				new JournalLineRequest(debitAccount, new BigDecimal(amount), null, null),
				new JournalLineRequest(creditAccount, null, new BigDecimal(amount), null))));
	}

}
