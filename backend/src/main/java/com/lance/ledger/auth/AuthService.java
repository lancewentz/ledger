package com.lance.ledger.auth;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.auth.AuthDtos.LoginResponse;
import com.lance.ledger.auth.AuthDtos.MeResponse;
import com.lance.ledger.auth.AuthDtos.MyBusiness;
import com.lance.ledger.auth.AuthDtos.TokenResponse;
import com.lance.ledger.auth.AuthDtos.UserResponse;
import com.lance.ledger.business.BusinessStatus;
import com.lance.ledger.business.MembershipRepository;
import com.lance.ledger.business.MembershipRole;
import com.lance.ledger.common.BusinessRuleException;
import com.lance.ledger.common.NotFoundException;
import com.lance.ledger.common.UnauthorizedException;

/**
 * Login, the current user, and password changes (DESIGN.md §7.1). Every failed login is the same 401, whether the
 * email is unknown, the password wrong, or the user invited or deactivated; an unknown email still costs one BCrypt
 * check so timing doesn't reveal which accounts exist.
 */
@Service
@Transactional(readOnly = true)
public class AuthService {

	static final int PASSWORD_MIN_CHARS = 8;
	static final int PASSWORD_MAX_BYTES = 72;

	private final AppUserRepository users;
	private final MembershipRepository memberships;
	private final PasswordEncoder passwords;
	private final TokenService tokens;
	private final Clock clock;
	private final String dummyHash;

	public AuthService(AppUserRepository users, MembershipRepository memberships, PasswordEncoder passwords,
			TokenService tokens, Clock clock) {
		this.users = users;
		this.memberships = memberships;
		this.passwords = passwords;
		this.tokens = tokens;
		this.clock = clock;
		this.dummyHash = passwords.encode(UUID.randomUUID().toString());
	}

	public LoginResponse login(String email, String password) {
		var user = users.findByEmail(Emails.normalize(email)).orElse(null);
		var hash = user == null || user.getPasswordHash() == null ? dummyHash : user.getPasswordHash();
		boolean matches = passwords.matches(password, hash);
		if (user == null || !matches || user.getStatus() != UserStatus.ACTIVE) {
			throw new UnauthorizedException("invalid-credentials", "Invalid email or password",
					"The email or password is incorrect, or the account cannot log in.");
		}
		var token = tokens.issue(user);
		return new LoginResponse(token.token(), token.expiresAt(), UserResponse.from(user), businessesOf(user));
	}

	public MeResponse me(long userId) {
		var user = find(userId);
		return new MeResponse(UserResponse.from(user), businessesOf(user));
	}

	@Transactional
	public MeResponse rename(long userId, String displayName) {
		var user = find(userId);
		user.rename(displayName.strip());
		users.flush();
		return me(userId);
	}

	/** Changes the password and returns a new token; every earlier token stops working (A7). */
	@Transactional
	public TokenResponse changePassword(long userId, String currentPassword, String newPassword) {
		var user = find(userId);
		if (!passwords.matches(currentPassword, user.getPasswordHash())) {
			throw new BusinessRuleException("wrong-password", "Current password is incorrect",
					"The current password is incorrect.");
		}
		checkPolicy(newPassword);
		user.changePassword(passwords.encode(newPassword), clock.instant());
		users.flush();
		var token = tokens.issue(user);
		return new TokenResponse(token.token(), token.expiresAt());
	}

	/** DESIGN.md §5.4: 8–72 characters, at most 72 bytes in UTF-8 (BCrypt ignores the rest), no composition rules. */
	static void checkPolicy(String password) {
		if (password.length() < PASSWORD_MIN_CHARS
				|| password.getBytes(StandardCharsets.UTF_8).length > PASSWORD_MAX_BYTES) {
			throw new BusinessRuleException("invalid-password", "Password does not meet the rules",
					"A password must be at least " + PASSWORD_MIN_CHARS + " characters and at most "
							+ PASSWORD_MAX_BYTES + " bytes.");
		}
	}

	private AppUser find(long userId) {
		return users.findById(userId).orElseThrow(() -> new NotFoundException("User", userId));
	}

	private List<MyBusiness> businessesOf(AppUser user) {
		return memberships.businessesOf(user.getId()).stream()
			.map(b -> new MyBusiness(b.getId(), b.getName(), BusinessStatus.valueOf(b.getStatus()),
					MembershipRole.valueOf(b.getRole())))
			.toList();
	}

}
