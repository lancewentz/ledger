package com.lance.ledger.account;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /accounts} and {@code PUT /accounts/{id}}. PUT replaces every field; {@code code} and
 * {@code type} may only change while the account has no postings.
 */
public record AccountRequest(
		@NotBlank @Size(max = 20)
		@Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]*", message = "must be letters, digits, '.', '_' or '-', starting with a letter or digit")
		String code,
		@NotBlank @Size(max = 100) String name,
		@NotNull AccountType type,
		@Size(max = 500) String description,
		Long parentId) {

	/** Trims the name and turns a blank description into null. */
	AccountRequest normalized() {
		var desc = description == null || description.isBlank() ? null : description.strip();
		return new AccountRequest(code, name.strip(), type, desc, parentId);
	}

}
