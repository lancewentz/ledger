package com.lance.ledger.business;

import org.springframework.stereotype.Component;

/**
 * Stand-in until memberships exist (Phase 5b): the placeholder {@code system} user counts as a member of every
 * business. Phase 5b replaces this with a lookup in {@code business_membership}.
 */
@Component
class PlaceholderBusinessMembership implements BusinessMembership {

	@Override
	public boolean isActiveMember(long userId, long businessId) {
		return true;
	}

}
