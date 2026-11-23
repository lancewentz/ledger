package com.lance.ledger.common;

import java.util.List;

import org.springframework.data.domain.Page;

/**
 * The JSON shape of every paginated list (DESIGN.md §7: {@code ?page=0&size=20&sort=...}). A stable record rather
 * than Spring Data's {@code PageImpl}, whose serialized form is not a supported contract.
 */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

	public static <T> PageResponse<T> of(Page<T> page) {
		return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements(),
				page.getTotalPages());
	}

}
