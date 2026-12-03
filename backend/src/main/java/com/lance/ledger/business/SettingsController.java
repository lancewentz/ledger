package com.lance.ledger.business;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.lance.ledger.auth.CurrentUser;
import com.lance.ledger.common.ForbiddenException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Year-end settings of one business (DESIGN.md §5.5, §7.5). Any member can read them; only business admins can change
 * them (403 otherwise).
 */
@RestController
@RequestMapping("/api/v1/businesses/{businessId}/settings")
@Tag(name = "Settings")
public class SettingsController {

	private final SettingsService service;
	private final MembershipRepository memberships;
	private final CurrentBusiness currentBusiness;
	private final CurrentUser currentUser;

	public SettingsController(SettingsService service, MembershipRepository memberships,
			CurrentBusiness currentBusiness, CurrentUser currentUser) {
		this.service = service;
		this.memberships = memberships;
		this.currentBusiness = currentBusiness;
		this.currentUser = currentUser;
	}

	@GetMapping
	@Operation(summary = "Get the year-end settings",
			description = "Fiscal year-end month, Retained Earnings account, lock date (and who last changed it), and "
					+ "the current fiscal year.")
	public SettingsResponse get() {
		return service.get(currentBusiness.id());
	}

	@PutMapping
	@Operation(summary = "Replace the year-end settings (business admins)",
			description = "Null clears the Retained Earnings account or the lock date. The account must be an EQUITY "
					+ "account of this business (422 retained-earnings-not-equity); the lock date can't be after today "
					+ "(422 lock-date-in-future). Entries dated on or before the lock date are rejected (R11).")
	public SettingsResponse update(@Valid @RequestBody SettingsRequest request) {
		var businessId = currentBusiness.id();
		if (!memberships.hasActiveRole(currentUser.id(), businessId, MembershipRole.BUSINESS_ADMIN.name())) {
			throw new ForbiddenException("business-admin-required", "Business admin role required",
					"Only business admins can change the settings of this business.");
		}
		return service.update(businessId, request);
	}

}
