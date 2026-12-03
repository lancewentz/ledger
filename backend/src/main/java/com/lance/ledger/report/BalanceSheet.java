package com.lance.ledger.report;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Assets = Liabilities + Equity as of a date, with the year-end close computed (DESIGN.md §5.5, §7.4). Equity shows the
 * Retained Earnings line, which includes revenue minus expense of all fiscal years before the one containing
 * {@code asOf} ({@code retainedEarnings}), and a computed "Current year net income" line for the current fiscal year up
 * to {@code asOf} ({@code currentNetIncome}). {@code balanced} is false only if there is a bug.
 */
public record BalanceSheet(LocalDate asOf, Instant generatedAt, ReportSection assets, ReportSection liabilities,
		ReportSection equity, String retainedEarnings, String currentNetIncome, String totalLiabilitiesAndEquity,
		boolean balanced) {
}
