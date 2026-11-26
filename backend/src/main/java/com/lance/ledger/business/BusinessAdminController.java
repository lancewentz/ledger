package com.lance.ledger.business;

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

import com.lance.ledger.common.PageResponse;
import com.lance.ledger.common.Search;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * System administration of businesses (DESIGN.md §7.6). {@code /admin/**} is for system admins only (security config).
 * None of these endpoints return accounting data.
 */
@RestController
@RequestMapping("/api/v1/admin/businesses")
@Tag(name = "Admin: businesses")
public class BusinessAdminController {

	private static final List<String> SORTABLE = List.of("name", "status", "createdAt", "updatedAt");

	private final BusinessService service;
	private final MemberService members;

	public BusinessAdminController(BusinessService service, MemberService members) {
		this.service = service;
		this.members = members;
	}

	@GetMapping
	@Operation(summary = "List businesses", description = "Filters: status, q (searches the name).")
	public PageResponse<BusinessResponse> list(@RequestParam(required = false) BusinessStatus status,
			@RequestParam(required = false) String q,
			@PageableDefault(size = 20, sort = "name", direction = Sort.Direction.ASC) Pageable pageable) {
		Search.requireSortable(pageable, SORTABLE);
		return PageResponse.of(service.list(status, q, pageable));
	}

	@GetMapping("/{id}")
	@Operation(summary = "Get a business")
	public BusinessResponse get(@PathVariable long id) {
		return service.get(id);
	}

	@PostMapping
	@Operation(summary = "Onboard a business",
			description = "Creates the business and its first business admin: a new email becomes an invited user, an "
					+ "existing account is added directly.")
	public ResponseEntity<BusinessResponse> create(@Valid @RequestBody BusinessCreateRequest request) {
		var created = service.create(request);
		var location = ServletUriComponentsBuilder.fromCurrentRequest()
			.path("/{id}")
			.buildAndExpand(created.id())
			.toUri();
		return ResponseEntity.created(location).body(created);
	}

	@PutMapping("/{id}")
	@Operation(summary = "Rename a business")
	public BusinessResponse rename(@PathVariable long id, @Valid @RequestBody BusinessRequest request) {
		return service.rename(id, request);
	}

	@PostMapping("/{id}/suspend")
	@Operation(summary = "Suspend a business", description = "Its members get 403 until it is reactivated. Data is kept.")
	public BusinessResponse suspend(@PathVariable long id) {
		return service.suspend(id);
	}

	@PostMapping("/{id}/reactivate")
	@Operation(summary = "Reactivate a suspended business")
	public BusinessResponse reactivate(@PathVariable long id) {
		return service.reactivate(id);
	}

	@GetMapping("/{id}/members")
	@Operation(summary = "List a business's members")
	public List<MemberResponse> members(@PathVariable long id, @RequestParam(required = false) Boolean active,
			@RequestParam(required = false) String q) {
		return members.list(id, active, q);
	}

	@PostMapping("/{id}/members/{userId}/resend-invitation")
	@Operation(summary = "Send a member a new activation link",
			description = "For a member who hasn't activated yet; 409 otherwise.")
	public MemberResponse resendInvitation(@PathVariable long id, @PathVariable long userId) {
		return members.resendInvitation(id, userId);
	}

	@PostMapping("/{id}/admins")
	@Operation(summary = "Make someone a business admin (lockout repair)",
			description = "Adds or reactivates the person as an active business admin of the business.")
	public MemberResponse addAdmin(@PathVariable long id, @Valid @RequestBody AdminInviteRequest request) {
		return members.addAdmin(id, request.email(), request.displayName());
	}

}
