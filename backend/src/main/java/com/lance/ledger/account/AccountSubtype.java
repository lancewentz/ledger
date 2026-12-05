package com.lance.ledger.account;

/**
 * An optional marker on an account that the reports rely on (DESIGN.md §5.1, column {@code account.subtype}, V10).
 * Each subtype fits one account type only.
 */
public enum AccountSubtype {

	/** Cash and bank accounts: the dashboard's cash balance. */
	CASH(AccountType.ASSET),

	/** Owner's draws or dividends: closed into retained earnings at each fiscal year end, like income (§5.5). */
	DRAWS(AccountType.EQUITY);

	private final AccountType type;

	AccountSubtype(AccountType type) {
		this.type = type;
	}

	/** The only account type this subtype can be used with. */
	public AccountType type() {
		return type;
	}

}
