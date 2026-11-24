package com.lance.ledger.auth;

/** The user making the current request, recorded as {@code journal_entry.created_by}. */
public interface CurrentUser {

	/** The {@code app_user.id} of the current user. */
	long id();

}
