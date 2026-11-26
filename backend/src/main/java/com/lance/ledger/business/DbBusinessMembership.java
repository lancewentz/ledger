package com.lance.ledger.business;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** A1 from {@code business_membership}: an active membership of an ACTIVE user, checked on every request. */
@Component
class DbBusinessMembership implements BusinessMembership {

	private final MembershipRepository memberships;

	DbBusinessMembership(MembershipRepository memberships) {
		this.memberships = memberships;
	}

	@Override
	@Transactional(readOnly = true)
	public boolean isActiveMember(long userId, long businessId) {
		return memberships.isActiveMember(userId, businessId);
	}

}
