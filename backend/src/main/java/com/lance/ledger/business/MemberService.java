package com.lance.ledger.business;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.auth.UserService;
import com.lance.ledger.common.ConflictException;
import com.lance.ledger.common.NotFoundException;
import com.lance.ledger.common.Search;

/**
 * Members of a business (DESIGN.md §7.5, §7.6). Every method names its business explicitly: business admins reach it
 * through {@code /businesses/{businessId}/members} (after the access and role checks), system admins through
 * {@code /admin/businesses/{id}}. Demoting or deactivating the last business admin is a 409 (A4).
 */
@Service
@Transactional(readOnly = true)
public class MemberService {

	private final MembershipRepository memberships;
	private final BusinessRepository businesses;
	private final UserService users;
	private final LastAdminGuard lastAdminGuard;

	public MemberService(MembershipRepository memberships, BusinessRepository businesses, UserService users,
			LastAdminGuard lastAdminGuard) {
		this.memberships = memberships;
		this.businesses = businesses;
		this.users = users;
		this.lastAdminGuard = lastAdminGuard;
	}

	public List<MemberResponse> list(long businessId, Boolean active, String q) {
		requireBusiness(businessId);
		return memberships.members(businessId, active, Search.likePattern(q)).stream().map(MemberResponse::from)
			.toList();
	}

	public MemberResponse get(long businessId, long userId) {
		return memberships.member(businessId, userId).map(MemberResponse::from)
			.orElseThrow(() -> new NotFoundException("Member", userId));
	}

	/**
	 * Adds a person to the business: a new email becomes an invited user, an existing account is added as it is. An
	 * existing membership is a 409, whether active or not (an inactive one is reactivated with {@link #activate}).
	 */
	@Transactional
	public MemberResponse invite(long businessId, String email, String displayName, MembershipRole role) {
		requireBusiness(businessId);
		var user = users.findOrInviteMember(email, displayName);
		var existing = memberships.findByBusinessIdAndUserId(businessId, user.getId());
		if (existing.isPresent()) {
			throw existing.get().isActive()
					? new ConflictException("already-member", "Already a member",
							user.getEmail() + " is already a member of this business.")
					: new ConflictException("inactive-member", "Membership is deactivated",
							user.getEmail() + " is a deactivated member of this business. Reactivate the membership "
									+ "instead.");
		}
		memberships.saveAndFlush(new Membership(businessId, user.getId(), role));
		return get(businessId, user.getId());
	}

	/**
	 * Lockout repair for system admins: makes the person an active business admin, whether or not they are already a
	 * member.
	 */
	@Transactional
	public MemberResponse addAdmin(long businessId, String email, String displayName) {
		requireBusiness(businessId);
		var user = users.findOrInviteMember(email, displayName);
		var membership = memberships.findByBusinessIdAndUserId(businessId, user.getId())
			.orElseGet(() -> new Membership(businessId, user.getId(), MembershipRole.BUSINESS_ADMIN));
		membership.setRole(MembershipRole.BUSINESS_ADMIN);
		membership.setActive(true);
		memberships.saveAndFlush(membership);
		return get(businessId, user.getId());
	}

	@Transactional
	public MemberResponse changeRole(long businessId, long userId, MembershipRole role) {
		var membership = find(businessId, userId);
		if (membership.isActiveAdmin() && role != MembershipRole.BUSINESS_ADMIN) {
			lastAdminGuard.requireAnotherAdmin(businessId, userId);
		}
		membership.setRole(role);
		memberships.flush();
		return get(businessId, userId);
	}

	@Transactional
	public MemberResponse deactivate(long businessId, long userId) {
		var membership = find(businessId, userId);
		if (membership.isActiveAdmin()) {
			lastAdminGuard.requireAnotherAdmin(businessId, userId);
		}
		membership.setActive(false);
		memberships.flush();
		return get(businessId, userId);
	}

	@Transactional
	public MemberResponse activate(long businessId, long userId) {
		find(businessId, userId).setActive(true);
		memberships.flush();
		return get(businessId, userId);
	}

	private Membership find(long businessId, long userId) {
		return memberships.findByBusinessIdAndUserId(businessId, userId)
			.orElseThrow(() -> new NotFoundException("Member", userId));
	}

	private void requireBusiness(long businessId) {
		if (!businesses.existsById(businessId)) {
			throw new NotFoundException("Business", businessId);
		}
	}

}
