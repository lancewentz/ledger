package com.lance.ledger.account;

import java.time.Instant;

/**
 * A single account, including its current balance in its normal direction (DESIGN.md §5.1), as a money string.
 * {@code hasPostings} tells clients whether {@code code} and {@code type} are still editable.
 */
public record AccountResponse(
		Long id,
		String code,
		String name,
		AccountType type,
		AccountSubtype subtype,
		Long parentId,
		String description,
		boolean active,
		boolean hasPostings,
		String balance,
		Instant createdAt,
		Instant updatedAt) {
}
