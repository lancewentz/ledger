package com.lance.ledger.report;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Every account with a non-zero balance as of a date. {@code balanced} is false only if there is a bug. */
public record TrialBalance(LocalDate asOf, Instant generatedAt, List<TrialBalanceRow> accounts, String totalDebits,
		String totalCredits, boolean balanced) {
}
