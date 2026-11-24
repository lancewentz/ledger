package com.lance.ledger.report;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.lance.ledger.account.AccountType;

/**
 * General ledger for one account (DESIGN.md §7.2). {@code openingBalance} covers everything dated before {@code from}
 * (zero when {@code from} is null); {@code closingBalance} = opening + the lines shown. Balances are in the account's
 * normal direction. A null {@code from} or {@code to} means unbounded.
 */
public record AccountLedger(Long accountId, String code, String name, AccountType type, LocalDate from, LocalDate to,
		Instant generatedAt, String openingBalance, List<LedgerLine> lines, String totalDebits, String totalCredits,
		String closingBalance) {
}
