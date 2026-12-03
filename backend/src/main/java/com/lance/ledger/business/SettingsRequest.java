package com.lance.ledger.business;

import java.time.LocalDate;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code PUT /businesses/{businessId}/settings} (DESIGN.md §7.5): a full replace. A null account or lock date
 * clears it.
 */
public record SettingsRequest(
		@NotNull @Min(1) @Max(12) Integer fiscalYearEndMonth,
		Long retainedEarningsAccountId,
		LocalDate lockedThrough) {
}
