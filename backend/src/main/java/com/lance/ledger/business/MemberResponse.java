package com.lance.ledger.business;

import com.lance.ledger.auth.UserStatus;

/** One member of a business (DESIGN.md §7.5). {@code active} is the membership; {@code userStatus} the login. */
public record MemberResponse(Long userId, String email, String displayName, MembershipRole role, boolean active,
		UserStatus userStatus) {

	static MemberResponse from(MembershipRepository.MemberRow row) {
		return new MemberResponse(row.getUserId(), row.getEmail(), row.getDisplayName(),
				MembershipRole.valueOf(row.getRole()), row.getActive(), UserStatus.valueOf(row.getUserStatus()));
	}

}
