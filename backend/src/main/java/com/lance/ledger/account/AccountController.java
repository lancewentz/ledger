package com.lance.ledger.account;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import com.lance.ledger.auth.CurrentUser;
import com.lance.ledger.business.CurrentBusiness;
import com.lance.ledger.business.MembershipRepository;
import com.lance.ledger.business.MembershipRole;
import com.lance.ledger.common.ForbiddenException;
import com.lance.ledger.common.PageResponse;
import com.lance.ledger.common.Search;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Chart of accounts of one business (DESIGN.md §7.2). The business access check validates {@code businessId} and puts
 * it in scope before any method here runs. There is no DELETE (R7).
 */
@RestController
@RequestMapping("/api/v1/businesses/{businessId}/accounts")
@Tag(name = "Accounts")
public class AccountController {

	private static final List<String> SORTABLE = List.of("code", "name", "type", "active", "createdAt", "updatedAt");

	private final AccountService service;
	private final StarterChartService starterChart;
	private final MembershipRepository memberships;
	private final CurrentBusiness currentBusiness;
	private final CurrentUser currentUser;

	public AccountController(AccountService service, StarterChartService starterChart,
			MembershipRepository memberships, CurrentBusiness currentBusiness, CurrentUser currentUser) {
		this.service = service;
		this.starterChart = starterChart;
		this.memberships = memberships;
		this.currentBusiness = currentBusiness;
		this.currentUser = currentUser;
	}

	@GetMapping
	@Operation(summary = "List accounts", description = "Filters: type, active, q (searches code and name).")
	public PageResponse<AccountSummary> list(@RequestParam(required = false) AccountType type,
			@RequestParam(required = false) Boolean active, @RequestParam(required = false) String q,
			@PageableDefault(size = 20, sort = "code", direction = Sort.Direction.ASC) Pageable pageable) {
		Search.requireSortable(pageable, SORTABLE);
		return PageResponse.of(service.list(type, active, q, pageable));
	}

	@GetMapping("/{id}")
	@Operation(summary = "Get an account with its current balance")
	public AccountResponse get(@PathVariable long id) {
		return service.get(id);
	}

	@PostMapping
	@Operation(summary = "Create an account")
	public ResponseEntity<AccountResponse> create(@Valid @RequestBody AccountRequest request) {
		var created = service.create(request);
		var location = ServletUriComponentsBuilder.fromCurrentRequest()
			.path("/{id}")
			.buildAndExpand(created.id())
			.toUri();
		return ResponseEntity.created(location).body(created);
	}

	@PostMapping("/starter-chart")
	@Operation(summary = "Add the standard accounts (business admins)",
			description = "Adds the starter chart of accounts and makes its 3900 the Retained Earnings account. Only "
					+ "while the business has no accounts at all (409 accounts-exist otherwise).")
	public ResponseEntity<List<AccountSummary>> addStarterChart() {
		var businessId = currentBusiness.id();
		if (!memberships.hasActiveRole(currentUser.id(), businessId, MembershipRole.BUSINESS_ADMIN.name())) {
			throw new ForbiddenException("business-admin-required", "Business admin role required",
					"Only business admins can add the standard accounts.");
		}
		var created = starterChart.addTo(businessId);
		var location = ServletUriComponentsBuilder.fromCurrentContextPath()
			.path("/api/v1/businesses/{businessId}/accounts")
			.buildAndExpand(businessId)
			.toUri();
		return ResponseEntity.created(location).body(created);
	}

	@PutMapping("/{id}")
	@Operation(summary = "Update an account",
			description = "Replaces code, name, type, description and parent. Code and type are locked once the account has postings.")
	public AccountResponse update(@PathVariable long id, @Valid @RequestBody AccountRequest request) {
		return service.update(id, request);
	}

	@PostMapping("/{id}/deactivate")
	@Operation(summary = "Deactivate an account", description = "Inactive accounts cannot receive new postings.")
	public AccountResponse deactivate(@PathVariable long id) {
		return service.deactivate(id);
	}

	@PostMapping("/{id}/activate")
	@Operation(summary = "Reactivate an account")
	public AccountResponse activate(@PathVariable long id) {
		return service.activate(id);
	}

}
