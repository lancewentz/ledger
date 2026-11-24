package com.lance.ledger.report;

import java.time.Instant;
import java.time.LocalDate;

/** Revenue, expenses and net income for entries dated in {@code [from, to]}. A null {@code from} means "all time". */
public record IncomeStatement(LocalDate from, LocalDate to, Instant generatedAt, ReportSection revenue,
		ReportSection expenses, String netIncome) {
}
