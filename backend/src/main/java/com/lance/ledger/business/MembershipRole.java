package com.lance.ledger.business;

/**
 * A user's role in one business (DESIGN.md §5.4). Both roles have every accounting function; a business admin can also
 * manage the business's members.
 */
public enum MembershipRole {
	BUSINESS_ADMIN, USER
}
