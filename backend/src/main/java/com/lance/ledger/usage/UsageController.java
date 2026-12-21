package com.lance.ledger.usage;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.lance.ledger.business.BusinessStatus;
import com.lance.ledger.common.PageResponse;
import com.lance.ledger.common.Search;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Usage statistics (DESIGN.md §7.6). {@code /admin/**} is for system admins only. Counts and timestamps only, never
 * accounting data.
 */
@RestController
@RequestMapping("/api/v1/admin/usage")
@Tag(name = "Admin: usage")
public class UsageController {

	private final UsageService service;

	public UsageController(UsageService service) {
		this.service = service;
	}

	@GetMapping
	@Operation(summary = "Usage summary",
			description = "Active and recently logged-in users (system admins not counted), invited users, active "
					+ "businesses, and businesses and entries posted in the last 30 days.")
	public UsageSummary summary() {
		return service.summary();
	}

	@GetMapping("/businesses")
	@Operation(summary = "Activity per business",
			description = "Members, entries posted in the last 30 days and in total, and when the last one was posted. "
					+ "Filters: status, q (searches the name). Default sort: least recently posted first.")
	public PageResponse<BusinessActivity> businesses(@RequestParam(required = false) BusinessStatus status,
			@RequestParam(required = false) String q,
			@PageableDefault(size = 20, sort = "lastPostedAt", direction = Sort.Direction.ASC) Pageable pageable) {
		Search.requireSortable(pageable, UsageRepository.SORT_COLUMNS.keySet());
		return PageResponse.of(service.businesses(status, q, pageable));
	}

}
