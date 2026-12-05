package com.lance.ledger.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.lance.ledger.account.Account;
import com.lance.ledger.account.AccountRepository;
import com.lance.ledger.account.AccountType;
import com.lance.ledger.business.SettingsService;
import com.lance.ledger.business.YearEndSettings;
import com.lance.ledger.common.BadRequestException;
import com.lance.ledger.common.NotFoundException;
import com.lance.ledger.report.ReportRepository.AccountTotals;
import com.lance.ledger.report.ReportRepository.LedgerRow;
import com.lance.ledger.report.ReportRepository.YearSplitTotals;

/** Unit tests for report calculations (DESIGN.md §9) with the SQL layer mocked. */
class ReportServiceTests {

	private static final LocalDate TODAY = LocalDate.of(2026, 11, 23);
	/** Start of the December fiscal year containing TODAY. */
	private static final LocalDate FY_START = LocalDate.of(2026, 1, 1);
	private static final long BUSINESS = 3L;
	private static final YearEndSettings DECEMBER = new YearEndSettings(12, null, null);

	ReportRepository reports = mock(ReportRepository.class);
	AccountRepository accounts = mock(AccountRepository.class);
	SettingsService settings = mock(SettingsService.class);
	ReportService service = new ReportService(reports, accounts, () -> BUSINESS, settings,
			Clock.fixed(TODAY.atStartOfDay(ZoneOffset.UTC).toInstant(), ZoneOffset.UTC));

	/**
	 * Owner invests 50,000 cash; buys 2,000 equipment on credit; earns 3,000 service revenue in cash; pays 1,500 rent;
	 * an inactive overdraft account is credited 200 against cash (an asset with a credit balance); a pair of postings
	 * nets to zero on supplies.
	 */
	private static final List<AccountTotals> BOOKS = List.of(
			totals(1, "1000", AccountType.ASSET, "53200.00", "1500.00"),
			totals(2, "1050", AccountType.ASSET, "0.00", "200.00"),
			totals(3, "1500", AccountType.ASSET, "2000.00", "0.00"),
			totals(4, "2000", AccountType.LIABILITY, "0.00", "2000.00"),
			totals(5, "3000", AccountType.EQUITY, "0.00", "50000.00"),
			totals(6, "4100", AccountType.REVENUE, "0.00", "3000.00"),
			totals(7, "5000", AccountType.EXPENSE, "1500.00", "0.00"),
			totals(8, "5200", AccountType.EXPENSE, "40.00", "40.00"));

	@BeforeEach
	void emptyBooks() {
		when(settings.yearEnd(BUSINESS)).thenReturn(DECEMBER);
		when(reports.totalsSplitAt(any(), any())).thenReturn(new YearSplitTotals(List.of(), new BigDecimal("0.00")));
	}

	// --- trial balance -----------------------------------------------------------------------------------------------

	@Test
	void trialBalancePutsNetBalanceInOneColumnBySignAndSkipsZeros() {
		split(FY_START, TODAY, BOOKS, "0.00");

		var tb = service.trialBalance(null);

		assertThat(tb.asOf()).isEqualTo(TODAY);
		assertThat(tb.generatedAt()).isNotNull();
		assertThat(tb.accounts()).extracting(TrialBalanceRow::code)
			.containsExactly("1000", "1050", "1500", "2000", "3000", "4100", "5000");
		assertThat(tb.accounts().get(0)).extracting(TrialBalanceRow::debit, TrialBalanceRow::credit)
			.containsExactly("51700.00", "0.00");
		// An asset with a credit balance goes in the credit column.
		assertThat(tb.accounts().get(1)).extracting(TrialBalanceRow::debit, TrialBalanceRow::credit)
			.containsExactly("0.00", "200.00");
		assertThat(tb.totalDebits()).isEqualTo("55200.00");
		assertThat(tb.totalCredits()).isEqualTo("55200.00");
		assertThat(tb.balanced()).isTrue();
	}

	@Test
	void trialBalanceReportsABugAsUnbalanced() {
		split(FY_START, TODAY, List.of(totals(1, "1000", AccountType.ASSET, "10.00", "0.00")), "0.00");
		assertThat(service.trialBalance(TODAY).balanced()).isFalse();
	}

	@Test
	void trialBalanceOfEmptyBooksIsBalanced() {
		var tb = service.trialBalance(TODAY);
		assertThat(tb.accounts()).isEmpty();
		assertThat(tb.totalDebits()).isEqualTo("0.00");
		assertThat(tb.balanced()).isTrue();
	}

	// --- balance sheet -----------------------------------------------------------------------------------------------

	@Test
	void balanceSheetIncludesCurrentNetIncomeInEquityAndBalances() {
		var asOf = LocalDate.of(2026, 10, 31);
		split(FY_START, asOf, BOOKS, "0.00");

		var bs = service.balanceSheet(asOf);

		assertThat(bs.asOf()).isEqualTo(asOf);
		assertThat(bs.assets().lines()).extracting(ReportLine::code, ReportLine::amount)
			.containsExactly(tuple("1000", "51700.00"), tuple("1050", "-200.00"), tuple("1500", "2000.00"));
		assertThat(bs.assets().total()).isEqualTo("53500.00");
		assertThat(bs.liabilities().total()).isEqualTo("2000.00");
		assertThat(bs.currentNetIncome()).isEqualTo("1500.00");
		assertThat(bs.retainedEarnings()).isEqualTo("0.00");
		var netIncomeLine = bs.equity().lines().getLast();
		assertThat(netIncomeLine.accountId()).isNull();
		assertThat(netIncomeLine.name()).isEqualTo(ReportService.NET_INCOME_LINE);
		assertThat(netIncomeLine.amount()).isEqualTo("1500.00");
		assertThat(bs.equity().total()).isEqualTo("51500.00");
		assertThat(bs.totalLiabilitiesAndEquity()).isEqualTo("53500.00");
		assertThat(bs.balanced()).isTrue();
	}

	@Test
	void balanceSheetShowsANetLossAsNegativeNetIncome() {
		split(FY_START, TODAY, List.of(
				totals(1, "1000", AccountType.ASSET, "0.00", "300.00"),
				totals(7, "5000", AccountType.EXPENSE, "300.00", "0.00")), "0.00");

		var bs = service.balanceSheet(null);

		assertThat(bs.currentNetIncome()).isEqualTo("-300.00");
		assertThat(bs.assets().total()).isEqualTo("-300.00");
		assertThat(bs.balanced()).isTrue();
	}

	@Test
	void balanceSheetReportsABugAsUnbalanced() {
		split(FY_START, TODAY, List.of(totals(1, "1000", AccountType.ASSET, "10.00", "0.00")), "0.00");
		assertThat(service.balanceSheet(null).balanced()).isFalse();
	}

	// --- year end (DESIGN.md §5.5) ----------------------------------------------------------------------------------

	/**
	 * Owner put in 4,000 and the business made 1,000 in earlier fiscal years (in cash); this year revenue 2,500 and
	 * expense 1,500. All time: cash 6,000 = capital 4,000 + income 2,000. The split query has already taken the earlier
	 * years' revenue and expense out of their rows.
	 */
	private static final List<AccountTotals> TWO_YEARS = List.of(
			totals(1, "1000", AccountType.ASSET, "6000.00", "0.00"),
			totals(5, "3000", AccountType.EQUITY, "0.00", "4000.00"),
			totals(6, "4000", AccountType.REVENUE, "0.00", "2500.00"),
			totals(7, "5000", AccountType.EXPENSE, "1500.00", "0.00"));

	@Test
	void reportsSplitAtTheStartOfTheFiscalYearContainingAsOf() {
		when(settings.yearEnd(BUSINESS)).thenReturn(new YearEndSettings(6, null, null));
		var asOf = LocalDate.of(2027, 3, 15);

		service.trialBalance(asOf);
		service.balanceSheet(asOf);

		verify(reports, times(2)).totalsSplitAt(LocalDate.of(2026, 7, 1), asOf);
	}

	@Test
	void withoutARetainedEarningsAccountPriorYearsIncomeIsAComputedRowAfterTheBalanceSheetAccounts() {
		split(FY_START, TODAY, TWO_YEARS, "1000.00");

		var tb = service.trialBalance(null);

		assertThat(tb.accounts()).extracting(TrialBalanceRow::accountId, TrialBalanceRow::code, TrialBalanceRow::name,
				TrialBalanceRow::debit, TrialBalanceRow::credit)
			.containsExactly(tuple(1L, "1000", "Account 1000", "6000.00", "0.00"),
					tuple(5L, "3000", "Account 3000", "0.00", "4000.00"),
					tuple(null, null, ReportService.RETAINED_EARNINGS_LINE, "0.00", "1000.00"),
					tuple(6L, "4000", "Account 4000", "0.00", "2500.00"),
					tuple(7L, "5000", "Account 5000", "1500.00", "0.00"));
		assertThat(tb.totalDebits()).isEqualTo("7500.00");
		assertThat(tb.balanced()).isTrue();

		var bs = service.balanceSheet(null);

		assertThat(bs.equity().lines()).extracting(ReportLine::accountId, ReportLine::name, ReportLine::amount)
			.containsExactly(tuple(5L, "Account 3000", "4000.00"),
					tuple(null, ReportService.RETAINED_EARNINGS_LINE, "1000.00"),
					tuple(null, ReportService.NET_INCOME_LINE, "1000.00"));
		assertThat(bs.retainedEarnings()).isEqualTo("1000.00");
		assertThat(bs.currentNetIncome()).isEqualTo("1000.00");
		assertThat(bs.equity().total()).isEqualTo("6000.00");
		assertThat(bs.balanced()).isTrue();
	}

	@Test
	void aRetainedEarningsAccountWithoutPostingsShowsPriorYearsIncomeInCodeOrder() {
		when(settings.yearEnd(BUSINESS)).thenReturn(new YearEndSettings(12, 9L, null));
		var re = account(9, "3900", AccountType.EQUITY);
		when(accounts.findByIdAndBusinessId(9L, BUSINESS)).thenReturn(Optional.of(re));
		split(FY_START, TODAY, TWO_YEARS, "1000.00");

		var tb = service.trialBalance(null);

		assertThat(tb.accounts()).extracting(TrialBalanceRow::code, TrialBalanceRow::credit)
			.containsExactly(tuple("1000", "0.00"), tuple("3000", "4000.00"), tuple("3900", "1000.00"),
					tuple("4000", "2500.00"), tuple("5000", "0.00"));
		assertThat(tb.balanced()).isTrue();

		var bs = service.balanceSheet(null);

		assertThat(bs.equity().lines()).extracting(ReportLine::accountId, ReportLine::amount)
			.containsExactly(tuple(5L, "4000.00"), tuple(9L, "1000.00"), tuple(null, "1000.00"));
		assertThat(bs.retainedEarnings()).isEqualTo("1000.00");
		assertThat(bs.balanced()).isTrue();
	}

	@Test
	void priorYearsIncomeIsAddedToDirectPostingsOnTheRetainedEarningsAccount() {
		when(settings.yearEnd(BUSINESS)).thenReturn(new YearEndSettings(12, 9L, null));
		// An opening balance of 500 posted straight to Retained Earnings (against cash).
		split(FY_START, TODAY, List.of(
				totals(1, "1000", AccountType.ASSET, "6500.00", "0.00"),
				totals(5, "3000", AccountType.EQUITY, "0.00", "4000.00"),
				totals(9, "3900", AccountType.EQUITY, "0.00", "500.00"),
				totals(6, "4000", AccountType.REVENUE, "0.00", "2500.00"),
				totals(7, "5000", AccountType.EXPENSE, "1500.00", "0.00")), "1000.00");

		var tb = service.trialBalance(null);
		var bs = service.balanceSheet(null);

		assertThat(tb.accounts()).filteredOn(r -> "3900".equals(r.code())).singleElement()
			.extracting(TrialBalanceRow::credit).isEqualTo("1500.00");
		assertThat(tb.balanced()).isTrue();
		assertThat(bs.retainedEarnings()).isEqualTo("1500.00");
		assertThat(bs.equity().total()).isEqualTo("6500.00");
		assertThat(bs.balanced()).isTrue();
		verify(accounts, never()).findByIdAndBusinessId(9L, BUSINESS);
	}

	@Test
	void aPriorYearsLossIsADebitInRetainedEarnings() {
		split(FY_START, TODAY, List.of(
				totals(1, "1000", AccountType.ASSET, "3200.00", "0.00"),
				totals(5, "3000", AccountType.EQUITY, "0.00", "4000.00")), "-800.00");

		var tb = service.trialBalance(null);
		var bs = service.balanceSheet(null);

		assertThat(tb.accounts()).filteredOn(r -> r.accountId() == null).singleElement()
			.extracting(TrialBalanceRow::debit, TrialBalanceRow::credit).containsExactly("800.00", "0.00");
		assertThat(tb.balanced()).isTrue();
		assertThat(bs.retainedEarnings()).isEqualTo("-800.00");
		assertThat(bs.currentNetIncome()).isEqualTo("0.00");
		assertThat(bs.balanced()).isTrue();
	}

	@Test
	void noPriorYearsIncomeAndNoAccountMeansNoRetainedEarningsLine() {
		split(FY_START, TODAY, TWO_YEARS.subList(0, 2), "0.00");

		assertThat(service.balanceSheet(null).equity().lines()).extracting(ReportLine::name)
			.containsExactly("Account 3000", ReportService.NET_INCOME_LINE);
	}

	// --- income statement --------------------------------------------------------------------------------------------

	@Test
	void incomeStatementSumsRevenueAndExpensesForTheRange() {
		var from = LocalDate.of(2026, 10, 1);
		var to = LocalDate.of(2026, 10, 31);
		when(reports.totalsByAccount(from, to)).thenReturn(BOOKS);

		var is = service.incomeStatement(from, to);

		assertThat(is.from()).isEqualTo(from);
		assertThat(is.to()).isEqualTo(to);
		assertThat(is.revenue().lines()).extracting(ReportLine::code).containsExactly("4100");
		assertThat(is.revenue().total()).isEqualTo("3000.00");
		assertThat(is.expenses().lines()).extracting(ReportLine::code).containsExactly("5000");
		assertThat(is.expenses().total()).isEqualTo("1500.00");
		assertThat(is.netIncome()).isEqualTo("1500.00");
	}

	@Test
	void incomeStatementDefaultsToAllTimeUpToToday() {
		var is = service.incomeStatement(null, null);
		assertThat(is.from()).isNull();
		assertThat(is.to()).isEqualTo(TODAY);
		verify(reports).totalsByAccount(null, TODAY);
	}

	@Test
	void incomeStatementRejectsFromAfterTo() {
		assertThatThrownBy(() -> service.incomeStatement(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 11, 1)))
			.isInstanceOf(BadRequestException.class);
		assertThatThrownBy(() -> service.incomeStatement(TODAY.plusDays(1), null))
			.isInstanceOf(BadRequestException.class);
	}

	// --- ledger ------------------------------------------------------------------------------------------------------

	@Test
	void ledgerRunsBalanceInNormalDirectionFromOpeningBalance() {
		var account = account(4, "2000", AccountType.LIABILITY);
		when(accounts.findByIdAndBusinessId(4L, BUSINESS)).thenReturn(Optional.of(account));
		var from = LocalDate.of(2026, 11, 1);
		when(reports.totalsBefore(4L, from))
			.thenReturn(new BigDecimal[] { new BigDecimal("100.00"), new BigDecimal("600.00") });
		when(reports.ledgerRows(4L, from, TODAY)).thenReturn(List.of(
				row(1, "0.00", "250.00"), row(2, "700.00", "0.00"), row(3, "0.00", "50.25")));

		var ledger = service.ledger(4L, from, null);

		assertThat(ledger.to()).isEqualTo(TODAY); // no end date means today
		assertThat(ledger.openingBalance()).isEqualTo("500.00");
		assertThat(ledger.lines()).extracting(LedgerLine::balance)
			.containsExactly("750.00", "50.00", "100.25");
		assertThat(ledger.totalDebits()).isEqualTo("700.00");
		assertThat(ledger.totalCredits()).isEqualTo("300.25");
		assertThat(ledger.closingBalance()).isEqualTo("100.25");
	}

	@Test
	void ledgerWithoutFromStartsAtZero() {
		var cash = account(1, "1000", AccountType.ASSET);
		when(accounts.findByIdAndBusinessId(1L, BUSINESS)).thenReturn(Optional.of(cash));
		when(reports.ledgerRows(eq(1L), any(), any())).thenReturn(List.of(row(1, "10.00", "0.00")));

		var ledger = service.ledger(1L, null, null);

		assertThat(ledger.openingBalance()).isEqualTo("0.00");
		assertThat(ledger.closingBalance()).isEqualTo("10.00");
	}

	@Test
	void ledgerOfUnknownAccountIs404() {
		assertThatThrownBy(() -> service.ledger(99L, null, null)).isInstanceOf(NotFoundException.class);
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	private void split(LocalDate fyStart, LocalDate asOf, List<AccountTotals> totals, String priorYearsClosed) {
		when(reports.totalsSplitAt(fyStart, asOf)).thenReturn(new YearSplitTotals(totals, new BigDecimal(priorYearsClosed)));
	}

	private static AccountTotals totals(long id, String code, AccountType type, String debits, String credits) {
		return new AccountTotals(id, code, "Account " + code, type, null, new BigDecimal(debits),
				new BigDecimal(credits));
	}

	private static LedgerRow row(long entry, String debit, String credit) {
		return new LedgerRow(entry, entry, LocalDate.of(2026, 11, (int) entry), "entry " + entry, null, 1,
				new BigDecimal(debit), new BigDecimal(credit), null);
	}

	private static Account account(long id, String code, AccountType type) {
		var account = mock(Account.class);
		when(account.getId()).thenReturn(id);
		when(account.getCode()).thenReturn(code);
		when(account.getName()).thenReturn("Account " + code);
		when(account.getType()).thenReturn(type);
		return account;
	}

}
