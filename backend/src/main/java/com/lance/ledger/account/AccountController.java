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

import com.lance.ledger.common.BadRequestException;
import com.lance.ledger.common.PageResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Chart of accounts (DESIGN.md §7.2). There is no DELETE (R7); the ledger endpoint arrives in Phase 4. */
@RestController
@RequestMapping("/api/v1/accounts")
@Tag(name = "Accounts")
public class AccountController {

	/**
	 * The list query is a custom JPQL {@code @Query}, so an unknown sort property reaches Hibernate as a 500 rather
	 * than a Spring Data {@code PropertyReferenceException}. Whitelist instead.
	 */
	private static final List<String> SORTABLE = List.of("code", "name", "type", "active", "createdAt", "updatedAt");

	private final AccountService service;

	public AccountController(AccountService service) {
		this.service = service;
	}

	@GetMapping
	@Operation(summary = "List accounts", description = "Filters: type, active, q (searches code and name).")
	public PageResponse<AccountSummary> list(@RequestParam(required = false) AccountType type,
			@RequestParam(required = false) Boolean active, @RequestParam(required = false) String q,
			@PageableDefault(size = 20, sort = "code", direction = Sort.Direction.ASC) Pageable pageable) {
		for (Sort.Order order : pageable.getSort()) {
			if (!SORTABLE.contains(order.getProperty())) {
				throw new BadRequestException("Cannot sort by '" + order.getProperty() + "'. Allowed: "
						+ String.join(", ", SORTABLE) + ".");
			}
		}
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
