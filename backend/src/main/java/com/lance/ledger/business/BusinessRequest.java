package com.lance.ledger.business;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /admin/businesses} and {@code PUT /admin/businesses/{id}}. Phase 5c adds the first business
 * admin to the create request (DESIGN.md §7.6).
 */
public record BusinessRequest(@NotBlank @Size(max = 100) String name) {
}
