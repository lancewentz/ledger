package com.lance.ledger.auth;

import org.springframework.stereotype.Component;

/** The current user is the authenticated JWT principal (replaces the Phase 3 placeholder user). */
@Component
class SecurityCurrentUser implements CurrentUser {

	@Override
	public long id() {
		return AuthenticatedUser.current().id();
	}

}
