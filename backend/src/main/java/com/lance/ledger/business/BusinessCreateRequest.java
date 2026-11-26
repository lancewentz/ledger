package com.lance.ledger.business;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /admin/businesses}: onboarding creates the business together with its first business admin, an
 * invited user or an existing account (DESIGN.md §7.6), because a business always has an admin (A4).
 */
public record BusinessCreateRequest(
		@NotBlank @Size(max = 100) String name,
		@NotNull @Valid AdminInviteRequest admin) {
}
