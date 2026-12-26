package com.lance.ledger.business;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /admin/businesses}: onboarding creates the business together with its first business admin, an
 * invited user or an existing account (DESIGN.md §7.6), because a business always has an admin (A4).
 * {@code starterChart: true} also adds the starter chart of accounts (§5.6); null (missing) means false.
 */
public record BusinessCreateRequest(
		@NotBlank @Size(max = 100) String name,
		@NotNull @Valid AdminInviteRequest admin,
		Boolean starterChart) {

	boolean wantsStarterChart() {
		return Boolean.TRUE.equals(starterChart);
	}

}
