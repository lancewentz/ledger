package com.lance.ledger.common;

import java.util.Collection;
import java.util.Locale;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Helpers for list endpoints: free-text search patterns and sort validation. */
public final class Search {

	private Search() {
	}

	/**
	 * Lower-case, LIKE-escaped (escape character {@code !}) contains-pattern for {@code ?q=}; matches everything when
	 * q is blank. Use with {@code lower(col) like :pattern escape '!'}.
	 */
	public static String likePattern(String q) {
		if (q == null || q.isBlank()) {
			return "%";
		}
		var escaped = q.strip().toLowerCase(Locale.ROOT)
			.replace("!", "!!")
			.replace("%", "!%")
			.replace("_", "!_");
		return "%" + escaped + "%";
	}

	/**
	 * Rejects a {@code ?sort=} property outside {@code allowed} with a 400. Lists backed by a custom {@code @Query}
	 * need this: an unknown property would otherwise reach Hibernate and fail as a 500.
	 */
	public static void requireSortable(Pageable pageable, Collection<String> allowed) {
		for (Sort.Order order : pageable.getSort()) {
			if (!allowed.contains(order.getProperty())) {
				throw new BadRequestException("Cannot sort by '" + order.getProperty() + "'. Allowed: "
						+ String.join(", ", allowed) + ".");
			}
		}
	}

}
