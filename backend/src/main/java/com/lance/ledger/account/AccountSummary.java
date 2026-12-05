package com.lance.ledger.account;

/** One row of the account list. Balances are on {@code GET /accounts/{id}} only. */
public record AccountSummary(
		Long id,
		String code,
		String name,
		AccountType type,
		AccountSubtype subtype,
		Long parentId,
		String description,
		boolean active) {

	static AccountSummary from(Account a) {
		return new AccountSummary(a.getId(), a.getCode(), a.getName(), a.getType(), a.getSubtype(), a.getParentId(),
				a.getDescription(), a.isActive());
	}

}
