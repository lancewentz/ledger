package com.lance.ledger.account;

import java.util.List;

/**
 * The standard small-business chart of accounts a new business can start with (DESIGN.md §5.6). The same set as the dev
 * seed (§6.3), with the subtypes set. Changing it affects only businesses that add it afterwards.
 */
public final class StarterChart {

	/** One account of the starter chart. */
	public record Entry(String code, String name, AccountType type, AccountSubtype subtype) {
	}

	/** Code of the account that becomes the business's Retained Earnings account (§5.5). */
	public static final String RETAINED_EARNINGS_CODE = "3900";

	public static final List<Entry> ACCOUNTS = List.of(
			new Entry("1000", "Cash", AccountType.ASSET, AccountSubtype.CASH),
			new Entry("1100", "Accounts Receivable", AccountType.ASSET, null),
			new Entry("1500", "Equipment", AccountType.ASSET, null),
			new Entry("2000", "Accounts Payable", AccountType.LIABILITY, null),
			new Entry("2100", "Loan Payable", AccountType.LIABILITY, null),
			new Entry("3000", "Owner's Capital", AccountType.EQUITY, null),
			new Entry("3100", "Owner's Draws", AccountType.EQUITY, AccountSubtype.DRAWS),
			new Entry(RETAINED_EARNINGS_CODE, "Retained Earnings", AccountType.EQUITY, null),
			new Entry("4000", "Sales Revenue", AccountType.REVENUE, null),
			new Entry("4100", "Service Revenue", AccountType.REVENUE, null),
			new Entry("5000", "Rent Expense", AccountType.EXPENSE, null),
			new Entry("5100", "Utilities Expense", AccountType.EXPENSE, null),
			new Entry("5200", "Supplies Expense", AccountType.EXPENSE, null),
			new Entry("5300", "Wages Expense", AccountType.EXPENSE, null));

	private StarterChart() {
	}

}
