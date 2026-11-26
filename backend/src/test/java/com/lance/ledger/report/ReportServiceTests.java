package com.lance.ledger.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.lance.ledger.account.Account;
import com.lance.ledger.account.AccountRepository;
import com.lance.ledger.account.AccountType;
import com.lance.ledger.common.BadRequestException;
import com.lance.ledger.common.NotFoundException;
import com.lance.ledger.report.ReportRepository.AccountTotals;
import com.lance.ledger.report.ReportRepository.LedgerRow;

/** Unit tests for report calculations (DESIGN.md §9) with the SQL layer mocked. */
class ReportServiceTests {

	private static final LocalDate TODAY = LocalDate.of(2026, 11, 23);
	private static final long BUSINESS = 3L;

	ReportRepository reports = mock(ReportRepository.class);
	AccountRepository accounts = mock(AccountRepository.class);
	ReportService service = new ReportService(reports, accounts, () -> BUSINESS,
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

	// --- trial balance -----------------------------------------------------------------------------------------------

	@Test
	void trialBalancePutsNetBalanceInOneColumnBySignAndSkipsZeros() {
		when(reports.totalsByAccount(null, TODAY)).thenReturn(BOOKS);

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
		when(reports.totalsByAccount(null, TODAY))
			.thenReturn(List.of(totals(1, "1000", AccountType.ASSET, "10.00", "0.00")));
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
		when(reports.totalsByAccount(null, asOf)).thenReturn(BOOKS);

		var bs = service.balanceSheet(asOf);

		assertThat(bs.asOf()).isEqualTo(asOf);
		assertThat(bs.assets().lines()).extracting(ReportLine::code, ReportLine::amount)
			.containsExactly(tuple("1000", "51700.00"), tuple("1050", "-200.00"), tuple("1500", "2000.00"));
		assertThat(bs.assets().total()).isEqualTo("53500.00");
		assertThat(bs.liabilities().total()).isEqualTo("2000.00");
		assertThat(bs.currentNetIncome()).isEqualTo("1500.00");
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
		when(reports.totalsByAccount(null, TODAY)).thenReturn(List.of(
				totals(1, "1000", AccountType.ASSET, "0.00", "300.00"),
				totals(7, "5000", AccountType.EXPENSE, "300.00", "0.00")));

		var bs = service.balanceSheet(null);

		assertThat(bs.currentNetIncome()).isEqualTo("-300.00");
		assertThat(bs.assets().total()).isEqualTo("-300.00");
		assertThat(bs.balanced()).isTrue();
	}

	@Test
	void balanceSheetReportsABugAsUnbalanced() {
		when(reports.totalsByAccount(null, TODAY))
			.thenReturn(List.of(totals(1, "1000", AccountType.ASSET, "10.00", "0.00")));
		assertThat(service.balanceSheet(null).balanced()).isFalse();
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
		when(reports.ledgerRows(4L, from, null)).thenReturn(List.of(
				row(1, "0.00", "250.00"), row(2, "700.00", "0.00"), row(3, "0.00", "50.25")));

		var ledger = service.ledger(4L, from, null);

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

	private static AccountTotals totals(long id, String code, AccountType type, String debits, String credits) {
		return new AccountTotals(id, code, "Account " + code, type, new BigDecimal(debits), new BigDecimal(credits));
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
