package com.lance.ledger.report;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.account.AccountRepository;
import com.lance.ledger.account.AccountType;
import com.lance.ledger.business.CurrentBusiness;
import com.lance.ledger.common.BadRequestException;
import com.lance.ledger.common.Money;
import com.lance.ledger.common.NotFoundException;
import com.lance.ledger.report.ReportRepository.AccountTotals;

/**
 * Account ledger and financial reports of the current business (DESIGN.md §7.2, §7.4), computed from posted lines on
 * each request. Each report
 * reads in one read-only transaction, so its numbers come from a single consistent snapshot. Accounts with a zero
 * balance (or, on the income statement, no net activity) are left out.
 */
@Service
@Transactional(readOnly = true)
public class ReportService {

	static final String NET_INCOME_LINE = "Current net income";

	private static final BigDecimal ZERO = new BigDecimal("0.00");

	private final ReportRepository reports;
	private final AccountRepository accounts;
	private final CurrentBusiness currentBusiness;
	private final Clock clock;

	public ReportService(ReportRepository reports, AccountRepository accounts, CurrentBusiness currentBusiness,
			Clock clock) {
		this.reports = reports;
		this.accounts = accounts;
		this.currentBusiness = currentBusiness;
		this.clock = clock;
	}

	public AccountLedger ledger(long accountId, LocalDate from, LocalDate to) {
		checkRange(from, to);
		var account = accounts.findByIdAndBusinessId(accountId, currentBusiness.id()).orElseThrow(() -> new NotFoundException("Account", accountId));
		var type = account.getType();

		var opening = ZERO;
		if (from != null) {
			var before = reports.totalsBefore(accountId, from);
			opening = type.balance(before[0], before[1]);
		}

		var running = opening;
		var debits = ZERO;
		var credits = ZERO;
		var lines = new ArrayList<LedgerLine>();
		for (var row : reports.ledgerRows(accountId, from, to)) {
			running = running.add(type.balance(row.debit(), row.credit()));
			debits = debits.add(row.debit());
			credits = credits.add(row.credit());
			lines.add(new LedgerLine(row.entryId(), row.entryNumber(), row.entryDate(), row.description(),
					row.reference(), row.lineNumber(), Money.format(row.debit()), Money.format(row.credit()),
					row.memo(), Money.format(running)));
		}
		return new AccountLedger(account.getId(), account.getCode(), account.getName(), type, from, to, now(),
				Money.format(opening), lines, Money.format(debits), Money.format(credits), Money.format(running));
	}

	public TrialBalance trialBalance(LocalDate asOf) {
		var date = asOf != null ? asOf : today();
		var rows = new ArrayList<TrialBalanceRow>();
		var totalDebits = ZERO;
		var totalCredits = ZERO;
		for (var t : reports.totalsByAccount(null, date)) {
			var net = t.debits().subtract(t.credits());
			if (net.signum() == 0) {
				continue;
			}
			var debit = net.signum() > 0 ? net : ZERO;
			var credit = net.signum() < 0 ? net.negate() : ZERO;
			totalDebits = totalDebits.add(debit);
			totalCredits = totalCredits.add(credit);
			rows.add(new TrialBalanceRow(t.accountId(), t.code(), t.name(), t.type(), Money.format(debit),
					Money.format(credit)));
		}
		return new TrialBalance(date, now(), rows, Money.format(totalDebits), Money.format(totalCredits),
				totalDebits.compareTo(totalCredits) == 0);
	}

	public BalanceSheet balanceSheet(LocalDate asOf) {
		var date = asOf != null ? asOf : today();
		var totals = reports.totalsByAccount(null, date);

		var assets = section(totals, AccountType.ASSET);
		var liabilities = section(totals, AccountType.LIABILITY);
		var netIncome = sum(totals, AccountType.REVENUE).subtract(sum(totals, AccountType.EXPENSE));

		var equityLines = new ArrayList<>(lines(totals, AccountType.EQUITY));
		equityLines.add(new ReportLine(null, null, NET_INCOME_LINE, AccountType.EQUITY, Money.format(netIncome)));
		var equityTotal = sum(totals, AccountType.EQUITY).add(netIncome);
		var equity = new ReportSection(equityLines, Money.format(equityTotal));

		var assetTotal = sum(totals, AccountType.ASSET);
		var liabilitiesAndEquity = sum(totals, AccountType.LIABILITY).add(equityTotal);
		return new BalanceSheet(date, now(), assets, liabilities, equity, Money.format(netIncome),
				Money.format(liabilitiesAndEquity), assetTotal.compareTo(liabilitiesAndEquity) == 0);
	}

	public IncomeStatement incomeStatement(LocalDate from, LocalDate to) {
		var end = to != null ? to : today();
		checkRange(from, end);
		var totals = reports.totalsByAccount(from, end);
		var netIncome = sum(totals, AccountType.REVENUE).subtract(sum(totals, AccountType.EXPENSE));
		return new IncomeStatement(from, end, now(), section(totals, AccountType.REVENUE),
				section(totals, AccountType.EXPENSE), Money.format(netIncome));
	}

	private static ReportSection section(List<AccountTotals> totals, AccountType type) {
		return new ReportSection(lines(totals, type), Money.format(sum(totals, type)));
	}

	private static List<ReportLine> lines(List<AccountTotals> totals, AccountType type) {
		return totals.stream()
			.filter(t -> t.type() == type && t.balance().signum() != 0)
			.map(t -> new ReportLine(t.accountId(), t.code(), t.name(), type, Money.format(t.balance())))
			.toList();
	}

	private static BigDecimal sum(List<AccountTotals> totals, AccountType type) {
		return totals.stream()
			.filter(t -> t.type() == type)
			.map(AccountTotals::balance)
			.reduce(ZERO, BigDecimal::add);
	}

	private static void checkRange(LocalDate from, LocalDate to) {
		if (from != null && to != null && from.isAfter(to)) {
			throw new BadRequestException("'from' (" + from + ") is after 'to' (" + to + ").");
		}
	}

	private LocalDate today() {
		return LocalDate.now(clock);
	}

	private Instant now() {
		return clock.instant();
	}

}
