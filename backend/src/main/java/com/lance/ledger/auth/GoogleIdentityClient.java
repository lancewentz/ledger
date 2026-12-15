package com.lance.ledger.auth;

import com.lance.ledger.common.UnauthorizedException;

/**
 * Finishes a Google sign-in (DESIGN.md §5.4): exchanges the authorization code and checks the ID token. Tests replace
 * the real {@link HttpGoogleIdentityClient} with a fake.
 */
public interface GoogleIdentityClient {

	/** Who Google says signed in. {@code subject} is the permanent account id; the email is verified. */
	record GoogleIdentity(String subject, String email, String name) {
	}

	/**
	 * @throws UnauthorizedException {@code google-sign-in-failed} if the code can't be exchanged or the ID token fails
	 * any check (signature, issuer, audience, expiry, nonce, verified email)
	 */
	GoogleIdentity exchange(String code, String codeVerifier, String nonce);

	static UnauthorizedException failed() {
		return new UnauthorizedException("google-sign-in-failed", "Google sign-in failed",
				"Google sign-in could not be completed. Try again.");
	}

}
