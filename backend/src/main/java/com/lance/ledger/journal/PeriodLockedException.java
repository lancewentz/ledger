package com.lance.ledger.journal;

import java.time.LocalDate;

import org.springframework.http.ProblemDetail;

import com.lance.ledger.common.BusinessRuleException;

/** 422 for R11, with the lock date as an extra Problem Details member so a client can show it. */
class PeriodLockedException extends BusinessRuleException {

	private final LocalDate lockedThrough;

	PeriodLockedException(LocalDate entryDate, LocalDate lockedThrough) {
		super("period-locked", "Period is locked", "Entries dated on or before " + lockedThrough
				+ " are locked; " + entryDate + " is in a closed period. Use a later date.");
		this.lockedThrough = lockedThrough;
	}

	@Override
	public ProblemDetail toProblemDetail() {
		var problem = super.toProblemDetail();
		problem.setProperty("lockedThrough", lockedThrough.toString());
		return problem;
	}

}
