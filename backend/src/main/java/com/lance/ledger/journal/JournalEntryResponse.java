package com.lance.ledger.journal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * An entry with its lines. {@code reversesEntryId} is set on a reversal; {@code reversedByEntryId} is set on an entry
 * that has been reversed (R8 allows one). {@code createdBy} is the user who posted it. {@code total} is the debit side, which equals the credit side.
 */
public record JournalEntryResponse(
		Long id,
		Long entryNumber,
		LocalDate entryDate,
		String description,
		String reference,
		Long reversesEntryId,
		Long reversedByEntryId,
		String total,
		Long createdBy,
		/** The poster's display name, so the audit trail shows who posted the entry. */
		String createdByName,
		Instant createdAt,
		List<JournalLineResponse> lines) {
}
