package com.lance.ledger.business;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of {@code PUT /admin/businesses/{id}}: rename. Creating takes a {@link BusinessCreateRequest}. */
public record BusinessRequest(@NotBlank @Size(max = 100) String name) {
}
