package com.lance.ledger.business;

import java.util.List;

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
import com.lance.ledger.common.ForbiddenException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Members of one business (DESIGN.md §7.5). Any member can read; changes need the business admin role (403 otherwise).
 * The business access check has already confirmed membership (A1). Not paginated: a business has few members.
 */
@RestController
@RequestMapping("/api/v1/businesses/{businessId}/members")
@Tag(name = "Members")
public class MemberController {

	private final MemberService service;
	private final MembershipRepository memberships;
	private final CurrentBusiness currentBusiness;
	private final CurrentUser currentUser;

	public MemberController(MemberService service, MembershipRepository memberships, CurrentBusiness currentBusiness,
			CurrentUser currentUser) {
		this.service = service;
		this.memberships = memberships;
		this.currentBusiness = currentBusiness;
		this.currentUser = currentUser;
	}

	@GetMapping
	@Operation(summary = "List members", description = "Filters: active (the membership), q (searches email and name).")
	public List<MemberResponse> list(@RequestParam(required = false) Boolean active,
			@RequestParam(required = false) String q) {
		return service.list(currentBusiness.id(), active, q);
	}

	@GetMapping("/{userId}")
	@Operation(summary = "Get a member")
	public MemberResponse get(@PathVariable long userId) {
		return service.get(currentBusiness.id(), userId);
	}

	@PostMapping
	@Operation(summary = "Invite a member (business admins)",
			description = "A new email becomes an invited user; an existing account is added directly.")
	public ResponseEntity<MemberResponse> invite(@Valid @RequestBody InviteRequest request) {
		var businessId = requireBusinessAdmin();
		var member = service.invite(businessId, request.email(), request.displayName(), request.role());
		var location = ServletUriComponentsBuilder.fromCurrentRequest()
			.path("/{userId}")
			.buildAndExpand(member.userId())
			.toUri();
		return ResponseEntity.created(location).body(member);
	}

	@PutMapping("/{userId}")
	@Operation(summary = "Change a member's role (business admins)",
			description = "Demoting the last business admin is a 409.")
	public MemberResponse changeRole(@PathVariable long userId, @Valid @RequestBody RoleRequest request) {
		return service.changeRole(requireBusinessAdmin(), userId, request.role());
	}

	@PostMapping("/{userId}/deactivate")
	@Operation(summary = "Remove a member from this business (business admins)",
			description = "The user keeps any other businesses. Deactivating the last business admin is a 409.")
	public MemberResponse deactivate(@PathVariable long userId) {
		return service.deactivate(requireBusinessAdmin(), userId);
	}

	@PostMapping("/{userId}/resend-invitation")
	@Operation(summary = "Send a new activation link (business admins)",
			description = "For a member who hasn't activated yet; 409 otherwise. Earlier links stop working.")
	public MemberResponse resendInvitation(@PathVariable long userId) {
		return service.resendInvitation(requireBusinessAdmin(), userId);
	}

	@PostMapping("/{userId}/activate")
	@Operation(summary = "Reactivate a membership (business admins)")
	public MemberResponse activate(@PathVariable long userId) {
		return service.activate(requireBusinessAdmin(), userId);
	}

	private long requireBusinessAdmin() {
		var businessId = currentBusiness.id();
		if (!memberships.hasActiveRole(currentUser.id(), businessId, MembershipRole.BUSINESS_ADMIN.name())) {
			throw new ForbiddenException("business-admin-required", "Business admin role required",
					"Only business admins can change the members of this business.");
		}
		return businessId;
	}

}
