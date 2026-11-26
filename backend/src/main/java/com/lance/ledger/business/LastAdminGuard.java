package com.lance.ledger.business;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.common.ConflictException;

/**
 * A4 (DESIGN.md §5.4): a business never loses its last business admin. The business row is locked first, so two
 * concurrent requests (two admins demoting each other) run one after the other and the second sees the first's result.
 * The V7 deferred trigger {@code business_has_admin} is the backstop.
 */
@Component
public class LastAdminGuard {

	private final BusinessRepository businesses;
	private final MembershipRepository memberships;

	LastAdminGuard(BusinessRepository businesses, MembershipRepository memberships) {
		this.businesses = businesses;
		this.memberships = memberships;
	}

	/** Throws 409 {@code last-business-admin} unless another admin of {@code businessId} remains without {@code userId}. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void requireAnotherAdmin(long businessId, long userId) {
		businesses.lockById(businessId);
		if (memberships.countOtherAdmins(businessId, userId) == 0) {
			throw new ConflictException("last-business-admin", "Last business admin",
					"User " + userId + " is the last business admin of business " + businessId
							+ ". Make another member a business admin first.");
		}
	}

	/** {@link #requireAnotherAdmin} for every business {@code userId} administers, locking them in id order. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void requireAnotherAdminEverywhere(long userId) {
		for (var businessId : memberships.businessesAdministeredBy(userId)) {
			requireAnotherAdmin(businessId, userId);
		}
	}

}
