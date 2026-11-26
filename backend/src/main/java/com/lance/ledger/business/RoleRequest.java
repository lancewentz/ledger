package com.lance.ledger.business;

import jakarta.validation.constraints.NotNull;

/** Body of {@code PUT /businesses/{businessId}/members/{userId}}. */
public record RoleRequest(@NotNull MembershipRole role) {
}
