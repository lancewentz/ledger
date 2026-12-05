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
import com.lance.ledger.business.SettingsService;
import com.lance.ledger.business.YearEndSettings;
import com.lance.ledger.common.BadRequestException;
import com.lance.ledger.common.Money;
import com.lance.ledger.common.NotFoundException;
import com.lance.ledger.report.ReportRepository.AccountTotals;
import com.lance.ledger.report.ReportRepository.YearSplitTotals;

/**
 * Account ledger and financial reports of the current business (DESIGN.md §7.2, §7.4), computed from posted lines on
 * each request. Each report's totals come from a single query, so they are one consistent snapshot. Accounts with a
 * zero balance (or, on the income statement, no net activity) are left out.
 * <p>
 * Year end is computed, never posted (§5.5): the trial balance and balance sheet split the books at the start of the
 * fiscal year containing {@code asOf}. Revenue, expense and draws (subtype DRAWS) show the current fiscal year only;
 * prior years' income less their draws is added to the Retained Earnings account, or shown on a computed
 * "Retained earnings" line when the business has none.
 */
@Service
@Transactional(readOnly = true)
public class ReportService {

	static final String NET_INCOME_LINE = "Current year net income";

	static final String RETAINED_EARNINGS_LINE = "Retained earnings";

	private static final BigDecimal ZERO = new BigDecimal("0.00");

	private final ReportRepository reports;
	private final AccountRepository accounts;
	private final CurrentBusiness currentBusiness;
	private final SettingsService settings;
	private final Clock clock;

	public ReportService(ReportRepository reports, AccountRepository accounts, CurrentBusiness currentBusiness,
			SettingsService settings, Clock clock) {
		this.reports = reports;
		this.accounts = accounts;
		this.currentBusiness = currentBusiness;
		this.settings = settings;
		this.clock = clock;
	}

	public AccountLedger ledger(long accountId, LocalDate from, LocalDate to) {
		var end = to != null ? to : today();
		checkRange(from, end);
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
		for (var row : reports.ledgerRows(accountId, from, end)) {
			running = running.add(type.balance(row.debit(), row.credit()));
			debits = debits.add(row.debit());
			credits = credits.add(row.credit());
			lines.add(new LedgerLine(row.entryId(), row.entryNumber(), row.entryDate(), row.description(),
					row.reference(), row.lineNumber(), Money.format(row.debit()), Money.format(row.credit()),
					row.memo(), Money.format(running)));
		}
		return new AccountLedger(account.getId(), account.getCode(), account.getName(), type, from, end, now(),
				Money.format(opening), lines, Money.format(debits), Money.format(credits), Money.format(running));
	}

	public TrialBalance trialBalance(LocalDate asOf) {
		var date = asOf != null ? asOf : today();
		var rows = new ArrayList<TrialBalanceRow>();
		var totalDebits = ZERO;
		var totalCredits = ZERO;
		for (var t : closeEarlierYears(date).totals()) {
			var net = t.debits().subtract(t.credits());
			if (net.signum() == 0) {
				continue;
			}
			var debit = net.signum() > 0 ? net : ZERO;
			var credit = net.signum() < 0 ? net.negate() : ZERO;
			totalDebits = totalDebits.add(debit);
			totalCredits = totalCredits.add(credit);
			rows.add(new TrialBalanceRow(t.accountId(), t.code(), t.name(), t.type(), t.subtype(), Money.format(debit),
					Money.format(credit)));
		}
		return new TrialBalance(date, now(), rows, Money.format(totalDebits), Money.format(totalCredits),
				totalDebits.compareTo(totalCredits) == 0);
	}

	public BalanceSheet balanceSheet(LocalDate asOf) {
		var date = asOf != null ? asOf : today();
		var closed = closeEarlierYears(date);
		var totals = closed.totals();

		var assets = section(totals, AccountType.ASSET);
		var liabilities = section(totals, AccountType.LIABILITY);
		var netIncome = sum(totals, AccountType.REVENUE).subtract(sum(totals, AccountType.EXPENSE));

		var equityLines = new ArrayList<>(lines(totals, AccountType.EQUITY));
		equityLines.add(new ReportLine(null, null, NET_INCOME_LINE, AccountType.EQUITY, Money.format(netIncome)));
		var equityTotal = sum(totals, AccountType.EQUITY).add(netIncome);
		var equity = new ReportSection(equityLines, Money.format(equityTotal));

		var assetTotal = sum(totals, AccountType.ASSET);
		var liabilitiesAndEquity = sum(totals, AccountType.LIABILITY).add(equityTotal);
		return new BalanceSheet(date, now(), assets, liabilities, equity, Money.format(closed.retainedEarnings()),
				Money.format(netIncome), Money.format(liabilitiesAndEquity),
				assetTotal.compareTo(liabilitiesAndEquity) == 0);
	}

	public IncomeStatement incomeStatement(LocalDate from, LocalDate to) {
		var end = to != null ? to : today();
		checkRange(from, end);
		var totals = reports.totalsByAccount(from, end);
		var netIncome = sum(totals, AccountType.REVENUE).subtract(sum(totals, AccountType.EXPENSE));
		return new IncomeStatement(from, end, now(), section(totals, AccountType.REVENUE),
				section(totals, AccountType.EXPENSE), Money.format(netIncome));
	}

	/**
	 * Totals as of {@code asOf} after the computed year-end close: revenue, expense and draws rows cover the current
	 * fiscal year only, and prior years' income less draws is credited to the Retained Earnings row. That row is the business's Retained
	 * Earnings account (added in code order if it has no postings yet) or, without one, a computed row placed after the
	 * balance-sheet accounts. The overall totals don't change.
	 *
	 * @param totals the rows, ordered by code
	 * @param retainedEarnings the Retained Earnings line's balance, prior years' income and draws included
	 */
	private record ClosedBooks(List<AccountTotals> totals, BigDecimal retainedEarnings) {
	}

	private ClosedBooks closeEarlierYears(LocalDate asOf) {
		YearEndSettings yearEnd = settings.yearEnd(currentBusiness.id());
		YearSplitTotals split = reports.totalsSplitAt(yearEnd.fiscalYearOf(asOf).start(), asOf);
		var prior = split.priorYearsClosed();
		var totals = new ArrayList<>(split.accounts());
		var accountId = yearEnd.retainedEarningsAccountId();

		if (accountId == null) {
			if (prior.signum() != 0) {
				int at = 0;
				for (int i = 0; i < totals.size(); i++) {
					if (!totals.get(i).type().closesAtYearEnd()) {
						at = i + 1;
					}
				}
				totals.add(at,
						new AccountTotals(null, null, RETAINED_EARNINGS_LINE, AccountType.EQUITY, null, ZERO, prior));
			}
			return new ClosedBooks(totals, prior);
		}

		for (int i = 0; i < totals.size(); i++) {
			var t = totals.get(i);
			if (accountId.equals(t.accountId())) {
				var closed = new AccountTotals(t.accountId(), t.code(), t.name(), t.type(), t.subtype(), t.debits(),
						t.credits().add(prior));
				totals.set(i, closed);
				return new ClosedBooks(totals, closed.balance());
			}
		}
		// No postings to the account through asOf: it shows prior years' income alone.
		if (prior.signum() == 0) {
			return new ClosedBooks(totals, ZERO);
		}
		var account = accounts.findByIdAndBusinessId(accountId, currentBusiness.id())
			.orElseThrow(() -> new IllegalStateException("Retained Earnings account " + accountId + " not found"));
		var row = new AccountTotals(account.getId(), account.getCode(), account.getName(), account.getType(),
				account.getSubtype(), ZERO, prior);
		int at = 0;
		while (at < totals.size() && totals.get(at).code() != null
				&& totals.get(at).code().compareTo(account.getCode()) < 0) {
			at++;
		}
		totals.add(at, row);
		return new ClosedBooks(totals, row.balance());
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
