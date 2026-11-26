package com.lance.ledger.business;

import java.time.Instant;

/**
 * A business as system admins see it: never any accounting data (DESIGN.md §5.4). {@code memberCount} counts active
 * memberships.
 */
public record BusinessResponse(Long id, String name, BusinessStatus status, long memberCount, Instant createdAt,
		Instant updatedAt) {

	static BusinessResponse from(Business b, long memberCount) {
		return new BusinessResponse(b.getId(), b.getName(), b.getStatus(), memberCount, b.getCreatedAt(),
				b.getUpdatedAt());
	}

}
