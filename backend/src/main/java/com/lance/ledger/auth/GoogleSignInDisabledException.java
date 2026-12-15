package com.lance.ledger.auth;

import org.springframework.http.HttpStatus;

import com.lance.ledger.common.ApiException;

/** 404 {@code google-disabled}: a Google endpoint was called while Google sign-in is not configured. */
class GoogleSignInDisabledException extends ApiException {

	GoogleSignInDisabledException() {
		super(HttpStatus.NOT_FOUND, "google-disabled", "Google sign-in is off",
				"Google sign-in is not configured on this server.");
	}

}
