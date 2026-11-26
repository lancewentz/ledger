package com.lance.ledger.auth;

import java.util.Locale;

/** Emails are compared and stored trimmed and lower-case (V7 {@code CHECK (email = lower(email))}). */
public final class Emails {

	private Emails() {
	}

	public static String normalize(String email) {
		return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
	}

}
