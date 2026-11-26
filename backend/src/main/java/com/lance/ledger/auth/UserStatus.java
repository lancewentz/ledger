package com.lance.ledger.auth;

/**
 * DESIGN.md §5.4: {@code INVITED} until the user sets a password; {@code DEACTIVATED} when a system admin switches the
 * user off everywhere. Users are never deleted, because journal entries record who posted them.
 */
public enum UserStatus {
	INVITED, ACTIVE, DEACTIVATED
}
