package com.lance.ledger.journal;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * One line of a new entry. Amounts are JSON strings such as {@code "1500.00"}; a missing amount means zero. R3
 * (non-negative, at most 2 decimals, fits the column) is checked here as a 400; R2 (exactly one side) by the service.
 */
public record JournalLineRequest(
		@NotNull Long accountId,
		@DecimalMin("0.00") @Digits(integer = 17, fraction = 2) BigDecimal debit,
		@DecimalMin("0.00") @Digits(integer = 17, fraction = 2) BigDecimal credit,
		@Size(max = 255) String memo) {
}
