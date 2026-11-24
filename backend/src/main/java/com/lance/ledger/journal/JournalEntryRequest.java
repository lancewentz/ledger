package com.lance.ledger.journal;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /journal-entries}. The two-line minimum (R1) is a business rule (422), checked by the service,
 * so {@code lines} only has an upper bound here.
 */
public record JournalEntryRequest(
		@NotNull LocalDate entryDate,
		@NotBlank @Size(max = 500) String description,
		@Size(max = 100) String reference,
		@NotNull @Size(max = 500) List<@NotNull @Valid JournalLineRequest> lines) {
}
