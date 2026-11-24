package com.lance.ledger.journal;

/** One line of an entry, with the account's code and name for display. Amounts are money strings. */
public record JournalLineResponse(
		int lineNumber,
		Long accountId,
		String accountCode,
		String accountName,
		String debit,
		String credit,
		String memo) {
}
