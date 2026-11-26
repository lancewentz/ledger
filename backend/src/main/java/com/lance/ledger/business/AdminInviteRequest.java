package com.lance.ledger.business;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * A person to make business admin (or system admin): the {@code admin} of {@code POST /admin/businesses}, and the body
 * of {@code POST /admin/businesses/{id}/admins} and {@code POST /admin/system-admins}. {@code displayName} is used
 * only when the email has no account yet.
 */
public record AdminInviteRequest(
		@NotBlank @Email @Size(max = 254) String email,
		@NotBlank @Size(max = 100) String displayName) {
}
