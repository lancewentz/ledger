package com.lance.ledger.journal;

import java.time.LocalDate;

import org.springframework.http.ProblemDetail;

import com.lance.ledger.common.BusinessRuleException;

/** 422 for R12, with the latest allowed date as an extra Problem Details member so a client can show it. */
class DateTooFarAheadException extends BusinessRuleException {

	private final LocalDate latestDate;

	DateTooFarAheadException(LocalDate entryDate, LocalDate latestDate) {
		super("date-too-far-ahead", "Date is too far ahead", "Entries can be dated up to " + latestDate
				+ ", the end of next fiscal year; " + entryDate + " is later. Check the year.");
		this.latestDate = latestDate;
	}

	@Override
	public ProblemDetail toProblemDetail() {
		var problem = super.toProblemDetail();
		problem.setProperty("latestDate", latestDate.toString());
		return problem;
	}

}
