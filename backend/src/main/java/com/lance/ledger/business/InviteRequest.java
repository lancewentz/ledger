package com.lance.ledger.business;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /businesses/{businessId}/members}. {@code displayName} is used only when the email has no
 * account yet.
 */
public record InviteRequest(
		@NotBlank @Email @Size(max = 254) String email,
		@NotBlank @Size(max = 100) String displayName,
		@NotNull MembershipRole role) {
}
