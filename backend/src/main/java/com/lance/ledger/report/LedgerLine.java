package com.lance.ledger.report;

import java.time.LocalDate;

/** One posting on an account's ledger, with the running balance after it in the account's normal direction. */
public record LedgerLine(Long entryId, Long entryNumber, LocalDate entryDate, String description, String reference,
		int lineNumber, String debit, String credit, String memo, String balance) {
}
