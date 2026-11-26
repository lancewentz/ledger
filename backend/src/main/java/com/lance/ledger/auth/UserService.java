package com.lance.ledger.auth;

import java.time.Clock;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.common.BusinessRuleException;
import com.lance.ledger.common.ConflictException;
import com.lance.ledger.common.NotFoundException;

/**
 * Finding and creating users for invitations (DESIGN.md §5.4). An email with no account becomes an {@code INVITED}
 * user with no password, who activates through the emailed link (see {@link Invitations}).
 */
@Service
public class UserService {

	private final AppUserRepository users;
	private final Clock clock;

	public UserService(AppUserRepository users, Clock clock) {
		this.users = users;
		this.clock = clock;
	}

	/**
	 * The user to add to a business: the existing account for {@code email}, or a new invited one. A system admin
	 * can't be a member (A6, 422), and a deactivated user must be reactivated by a system admin first (422).
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public AppUser findOrInviteMember(String email, String displayName) {
		var normalized = Emails.normalize(email);
		var existing = users.findByEmail(normalized);
		if (existing.isEmpty()) {
			return users.saveAndFlush(AppUser.invited(normalized, displayName.strip(), false, clock.instant()));
		}
		var user = existing.get();
		if (user.isSystemAdmin()) {
			throw new BusinessRuleException("system-admin-cannot-be-member", "System admins have no memberships",
					normalized + " is a system admin account. Business members need a separate account.");
		}
		if (user.getStatus() == UserStatus.DEACTIVATED) {
			throw new BusinessRuleException("user-deactivated", "User is deactivated",
					normalized + " is deactivated. A system admin must reactivate the account first.");
		}
		return user;
	}

	public AppUser find(long id) {
		return users.findById(id).orElseThrow(() -> new NotFoundException("User", id));
	}

	/** A new invited system admin. Any existing account with the email is a 409 (A6: separate accounts). */
	@Transactional(propagation = Propagation.MANDATORY)
	public AppUser inviteSystemAdmin(String email, String displayName) {
		var normalized = Emails.normalize(email);
		if (users.findByEmail(normalized).isPresent()) {
			throw new ConflictException("email-in-use", "Email already in use",
					normalized + " already has an account. A system admin needs an account of its own.");
		}
		return users.saveAndFlush(AppUser.invited(normalized, displayName.strip(), true, clock.instant()));
	}

}
