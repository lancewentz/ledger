package com.lance.ledger.journal;

import java.time.LocalDate;

/** A row in the entry list: the header and its total, without lines. */
public record JournalEntrySummary(
		Long id,
		Long entryNumber,
		LocalDate entryDate,
		String description,
		String reference,
		Long reversesEntryId,
		String total) {
}
