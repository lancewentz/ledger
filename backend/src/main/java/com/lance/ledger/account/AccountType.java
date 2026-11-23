package com.lance.ledger.account;

import java.math.BigDecimal;

/** The five account types and their normal balance (DESIGN.md §5.1). */
public enum AccountType {

	ASSET(NormalBalance.DEBIT),
	LIABILITY(NormalBalance.CREDIT),
	EQUITY(NormalBalance.CREDIT),
	REVENUE(NormalBalance.CREDIT),
	EXPENSE(NormalBalance.DEBIT);

	public enum NormalBalance {
		DEBIT, CREDIT
	}

	private final NormalBalance normalBalance;

	AccountType(NormalBalance normalBalance) {
		this.normalBalance = normalBalance;
	}

	public NormalBalance normalBalance() {
		return normalBalance;
	}

	/**
	 * The balance in this type's normal direction: debits − credits for debit-normal accounts, credits − debits for
	 * credit-normal ones. Positive means the account sits on its normal side.
	 */
	public BigDecimal balance(BigDecimal totalDebits, BigDecimal totalCredits) {
		return switch (normalBalance) {
			case DEBIT -> totalDebits.subtract(totalCredits);
			case CREDIT -> totalCredits.subtract(totalDebits);
		};
	}

}
