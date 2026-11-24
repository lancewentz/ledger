package com.lance.ledger.journal;

import java.time.LocalDate;

import jakarta.validation.constraints.Size;

/**
 * Optional body of {@code POST /journal-entries/{id}/reverse}. Defaults: today's date, and a description of
 * "Reversal of entry #N: original description".
 */
public record ReverseRequest(LocalDate entryDate, @Size(max = 500) String description) {
}
