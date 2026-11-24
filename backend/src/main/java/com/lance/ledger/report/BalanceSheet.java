package com.lance.ledger.report;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Assets = Liabilities + Equity as of a date. Equity includes a computed "Current net income" line (all revenue minus
 * all expense up to {@code asOf}), shown separately as {@code currentNetIncome}. {@code balanced} is false only if
 * there is a bug.
 */
public record BalanceSheet(LocalDate asOf, Instant generatedAt, ReportSection assets, ReportSection liabilities,
		ReportSection equity, String currentNetIncome, String totalLiabilitiesAndEquity, boolean balanced) {
}
