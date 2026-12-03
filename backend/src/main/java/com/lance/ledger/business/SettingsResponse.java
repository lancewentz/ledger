package com.lance.ledger.business;

import java.time.Instant;
import java.time.LocalDate;

import com.lance.ledger.common.FiscalYear;

/**
 * Year-end settings of a business (DESIGN.md §5.5, §7.5). {@code currentFiscalYear} is the fiscal year containing
 * today; the {@code lockedThroughChanged*} fields say who last changed the lock date and when (null if never).
 */
public record SettingsResponse(int fiscalYearEndMonth, AccountRef retainedEarningsAccount, LocalDate lockedThrough,
		Instant lockedThroughChangedAt, UserRef lockedThroughChangedBy, FiscalYear currentFiscalYear) {

	public record AccountRef(long id, String code, String name) {
	}

	public record UserRef(long id, String displayName) {
	}

}
