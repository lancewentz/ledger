package com.lance.ledger.business;

import java.time.LocalDate;

import com.lance.ledger.common.FiscalYear;

/**
 * A business's year-end settings (DESIGN.md §5.5), as the journal and the reports need them.
 *
 * @param fiscalYearEndMonth 1-12
 * @param retainedEarningsAccountId an EQUITY account of the business, or null
 * @param lockedThrough R11 lock date, or null when nothing is locked
 */
public record YearEndSettings(int fiscalYearEndMonth, Long retainedEarningsAccountId, LocalDate lockedThrough) {

	public FiscalYear fiscalYearOf(LocalDate date) {
		return FiscalYear.containing(date, fiscalYearEndMonth);
	}

	/** R11: true when an entry dated {@code date} would be on or before the lock date. */
	public boolean isLocked(LocalDate date) {
		return lockedThrough != null && !date.isAfter(lockedThrough);
	}

	static YearEndSettings of(Business b) {
		return new YearEndSettings(b.getFiscalYearEndMonth(), b.getRetainedEarningsAccountId(), b.getLockedThrough());
	}

}
