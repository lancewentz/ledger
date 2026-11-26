package com.lance.ledger.business;

import java.time.Instant;

/** A business as system admins see it: never any accounting data (DESIGN.md §5.4). */
public record BusinessResponse(Long id, String name, BusinessStatus status, Instant createdAt, Instant updatedAt) {

	static BusinessResponse from(Business b) {
		return new BusinessResponse(b.getId(), b.getName(), b.getStatus(), b.getCreatedAt(), b.getUpdatedAt());
	}

}
