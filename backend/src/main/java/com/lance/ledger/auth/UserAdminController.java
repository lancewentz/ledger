package com.lance.ledger.auth;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.lance.ledger.auth.UserAdminService.UserSummary;
import com.lance.ledger.business.AdminInviteRequest;
import com.lance.ledger.common.PageResponse;
import com.lance.ledger.common.Search;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** System administration of users (DESIGN.md §7.6). {@code /admin/**} is for system admins only. */
@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "Admin: users")
public class UserAdminController {

	private static final List<String> SORTABLE = List.of("email", "displayName", "status", "createdAt", "lastLoginAt");

	private final UserAdminService service;

	public UserAdminController(UserAdminService service) {
		this.service = service;
	}

	@GetMapping("/users")
	@Operation(summary = "List users", description = "Filters: status, systemAdmin, q (searches email and name).")
	public PageResponse<UserSummary> list(@RequestParam(required = false) UserStatus status,
			@RequestParam(required = false) Boolean systemAdmin, @RequestParam(required = false) String q,
			@PageableDefault(size = 20, sort = "email", direction = Sort.Direction.ASC) Pageable pageable) {
		Search.requireSortable(pageable, SORTABLE);
		return PageResponse.of(service.list(status, systemAdmin, q, pageable));
	}

	@PostMapping("/users/{id}/deactivate")
	@Operation(summary = "Deactivate a user everywhere",
			description = "Their tokens stop working at once. 409 if it would leave a business without a business "
					+ "admin, or no system admin.")
	public UserSummary deactivate(@PathVariable long id) {
		return service.deactivate(id);
	}

	@PostMapping("/users/{id}/activate")
	@Operation(summary = "Reactivate a user", description = "Back to ACTIVE, or INVITED if no password was ever set.")
	public UserSummary activate(@PathVariable long id) {
		return service.activate(id);
	}

	@PostMapping("/users/{id}/resend-invitation")
	@Operation(summary = "Send a new activation link",
			description = "For a user who hasn't activated yet (e.g. the link expired); 409 otherwise. Earlier links "
					+ "stop working.")
	public UserSummary resendInvitation(@PathVariable long id) {
		return service.resendInvitation(id);
	}

	@PostMapping("/system-admins")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Invite a system admin",
			description = "Emails an activation link. The email must not have an account yet (409).")
	public UserSummary inviteSystemAdmin(@Valid @RequestBody AdminInviteRequest request) {
		return service.inviteSystemAdmin(request.email(), request.displayName());
	}

}
