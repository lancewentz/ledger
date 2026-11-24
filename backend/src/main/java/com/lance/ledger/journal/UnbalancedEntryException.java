package com.lance.ledger.journal;

import java.math.BigDecimal;

import org.springframework.http.ProblemDetail;

import com.lance.ledger.common.BusinessRuleException;
import com.lance.ledger.common.Money;

/** 422 for R4, with both totals as extra Problem Details members (DESIGN.md §7.3 example). */
class UnbalancedEntryException extends BusinessRuleException {

	private final String totalDebits;
	private final String totalCredits;

	UnbalancedEntryException(BigDecimal totalDebits, BigDecimal totalCredits) {
		super("unbalanced-entry", "Journal entry is not balanced", "Total debits (" + Money.format(totalDebits)
				+ ") do not equal total credits (" + Money.format(totalCredits) + ").");
		this.totalDebits = Money.format(totalDebits);
		this.totalCredits = Money.format(totalCredits);
	}

	@Override
	public ProblemDetail toProblemDetail() {
		var problem = super.toProblemDetail();
		problem.setProperty("totalDebits", totalDebits);
		problem.setProperty("totalCredits", totalCredits);
		return problem;
	}

}
