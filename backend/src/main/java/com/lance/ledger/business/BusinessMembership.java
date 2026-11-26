package com.lance.ledger.business;

/** Whether a user may work in a business (DESIGN.md §5.4, A1). */
public interface BusinessMembership {

	/** True if {@code userId} is an active user with an active membership in {@code businessId}. */
	boolean isActiveMember(long userId, long businessId);

}
