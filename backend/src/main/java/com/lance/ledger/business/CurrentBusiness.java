package com.lance.ledger.business;

/**
 * The business the current request works in, taken from the {@code /businesses/{businessId}} path after the access
 * check (DESIGN.md §2 rule 9, §5.4). Services scope every accounting query with it; row-level security backs them up.
 */
@FunctionalInterface
public interface CurrentBusiness {

	/** The {@code business.id} of the current business. Throws {@link IllegalStateException} outside a business scope. */
	long id();

}
