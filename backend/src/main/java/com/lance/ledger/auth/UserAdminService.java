package com.lance.ledger.auth;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.business.LastAdminGuard;
import com.lance.ledger.business.MembershipRepository;
import com.lance.ledger.common.ConflictException;
import com.lance.ledger.common.NotFoundException;
import com.lance.ledger.common.Search;

/**
 * System-admin management of users (DESIGN.md §7.6). Deactivating a user switches them off everywhere at once: the
 * next request with any of their tokens is a 401 (A7). It is refused (409) if it would leave a business without a
 * business admin (A4) or the installation without a system admin (A5).
 */
@Service
@Transactional(readOnly = true)
public class UserAdminService {

	/**
	 * One row of the system-admin user list. {@code businessCount} counts active memberships; {@code lastLoginAt} is null
	 * if the user has never logged in (v1.4).
	 */
	public record UserSummary(Long id, String email, String displayName, UserStatus status, boolean systemAdmin,
			long businessCount, boolean googleConnected, Instant lastLoginAt) {
	}

	static final String SYSTEM_ADMIN_ROLE = "system administrator";

	private final AppUserRepository users;
	private final MembershipRepository memberships;
	private final LastAdminGuard lastAdminGuard;
	private final UserService userService;
	private final Invitations invitations;

	public UserAdminService(AppUserRepository users, MembershipRepository memberships, LastAdminGuard lastAdminGuard,
			UserService userService, Invitations invitations) {
		this.users = users;
		this.memberships = memberships;
		this.lastAdminGuard = lastAdminGuard;
		this.userService = userService;
		this.invitations = invitations;
	}

	public Page<UserSummary> list(UserStatus status, Boolean systemAdmin, String q, Pageable pageable) {
		var page = users.search(status, systemAdmin, Search.likePattern(q), neverLoggedInIsOldest(pageable));
		var counts = businessCounts(page.map(AppUser::getId).getContent());
		return page.map(u -> summary(u, counts));
	}

	@Transactional
	public UserSummary deactivate(long id) {
		var user = find(id);
		if (user.getStatus() == UserStatus.DEACTIVATED) {
			return summary(user);
		}
		if (user.isSystemAdmin()) {
			var remaining = users.lockRemainingSystemAdmins();
			if (remaining.stream().noneMatch(other -> other != id)) {
				throw new ConflictException("last-system-admin", "Last system admin",
						user.getEmail() + " is the last system admin. Invite another system admin first.");
			}
		}
		lastAdminGuard.requireAnotherAdminEverywhere(id);
		user.deactivate();
		users.flush();
		return summary(user);
	}

	@Transactional
	public UserSummary activate(long id) {
		var user = find(id);
		if (user.getStatus() == UserStatus.DEACTIVATED) {
			user.reactivate();
			users.flush();
		}
		return summary(user);
	}

	/** A new invited system admin, who gets an activation link by email. */
	@Transactional
	public UserSummary inviteSystemAdmin(String email, String displayName) {
		var user = userService.inviteSystemAdmin(email, displayName);
		invitations.notifyAdded(user, SYSTEM_ADMIN_ROLE);
		return summary(user);
	}

	/** A fresh activation link for any invited user (lockout repair when a link expired); 409 if not invited. */
	@Transactional
	public UserSummary resendInvitation(long id) {
		var user = find(id);
		invitations.resend(user, user.isSystemAdmin() ? SYSTEM_ADMIN_ROLE : "your businesses");
		return summary(user);
	}

	/**
	 * Sorting by {@code lastLoginAt}: users who never logged in count as the oldest, so they come first ascending and
	 * last descending. PostgreSQL's default does the opposite (NULL sorts as the largest value).
	 */
	static Pageable neverLoggedInIsOldest(Pageable pageable) {
		var orders = pageable.getSort().stream()
			.map(o -> !o.getProperty().equals("lastLoginAt") ? o : o.isAscending() ? o.nullsFirst() : o.nullsLast())
			.toList();
		return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(orders));
	}

	private AppUser find(long id) {
		return users.findById(id).orElseThrow(() -> new NotFoundException("User", id));
	}

	private UserSummary summary(AppUser user) {
		return summary(user, businessCounts(List.of(user.getId())));
	}

	private static UserSummary summary(AppUser user, Map<Long, Long> businessCounts) {
		return new UserSummary(user.getId(), user.getEmail(), user.getDisplayName(), user.getStatus(),
				user.isSystemAdmin(), businessCounts.getOrDefault(user.getId(), 0L), user.isGoogleConnected(),
				user.getLastLoginAt());
	}

	private Map<Long, Long> businessCounts(List<Long> userIds) {
		if (userIds.isEmpty()) {
			return Map.of();
		}
		return memberships.activeBusinessesPerUser(userIds).stream()
			.collect(Collectors.toMap(MembershipRepository.CountRow::getId, MembershipRepository.CountRow::getCount));
	}

}
