package com.lance.ledger.report;

import com.lance.ledger.account.AccountType;

/**
 * One account on the trial balance. Its net balance goes in exactly one column, chosen by sign rather than by account
 * type, so an asset with a credit balance (an overdraft) shows as a credit. The other column is {@code "0.00"}.
 */
public record TrialBalanceRow(Long accountId, String code, String name, AccountType type, String debit,
		String credit) {
}
