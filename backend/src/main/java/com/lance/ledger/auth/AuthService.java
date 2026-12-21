package com.lance.ledger.auth;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.auth.AuthDtos.GoogleProvider;
import com.lance.ledger.auth.AuthDtos.LinkCheckResponse;
import com.lance.ledger.auth.AuthDtos.LoginResponse;
import com.lance.ledger.auth.AuthDtos.MeResponse;
import com.lance.ledger.auth.AuthDtos.MyBusiness;
import com.lance.ledger.auth.AuthDtos.ProvidersResponse;
import com.lance.ledger.auth.AuthDtos.TokenResponse;
import com.lance.ledger.auth.AuthDtos.UserResponse;
import com.lance.ledger.auth.UserToken.Purpose;
import com.lance.ledger.business.BusinessStatus;
import com.lance.ledger.business.MembershipRepository;
import com.lance.ledger.business.MembershipRole;
import com.lance.ledger.common.BusinessRuleException;
import com.lance.ledger.common.ConflictException;
import com.lance.ledger.common.NotFoundException;
import com.lance.ledger.common.UnauthorizedException;

/**
 * Login, the current user, password changes, activation, password reset and Google sign-in (DESIGN.md §5.4, §7.1).
 * Every failed password login is the same 401, whether the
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
	private final UserTokenService links;
	private final AccountEmails emails;
	private final MailOutbox outbox;
	private final Clock clock;
	private final GoogleProperties googleProperties;
	private final GoogleIdentityClient google;
	private final String googleRedirectUri;
	private final String dummyHash;

	public AuthService(AppUserRepository users, MembershipRepository memberships, PasswordEncoder passwords,
			TokenService tokens, UserTokenService links, AccountEmails emails, MailOutbox outbox, Clock clock,
			GoogleProperties googleProperties, GoogleIdentityClient google, MailProperties mail) {
		this.users = users;
		this.memberships = memberships;
		this.passwords = passwords;
		this.tokens = tokens;
		this.links = links;
		this.emails = emails;
		this.outbox = outbox;
		this.clock = clock;
		this.googleProperties = googleProperties;
		this.google = google;
		this.googleRedirectUri = GoogleConfig.redirectUri(mail);
		this.dummyHash = passwords.encode(UUID.randomUUID().toString());
	}

	/** Read-write: a successful login records {@code last_login_at} (V12). */
	@Transactional
	public LoginResponse login(String email, String password) {
		var user = users.findByEmail(Emails.normalize(email)).orElse(null);
		var hash = user == null || user.getPasswordHash() == null ? dummyHash : user.getPasswordHash();
		boolean matches = passwords.matches(password, hash);
		if (user == null || !matches || user.getStatus() != UserStatus.ACTIVE) {
			throw invalidCredentials();
		}
		return loggedIn(user);
	}

	/**
	 * An invited user opens the activation link: sets a name and password, becomes ACTIVE, and is logged in. The
	 * password is checked before the link is used up, so a rejected password doesn't burn the link.
	 */
	@Transactional
	public LoginResponse activate(String token, String displayName, String password) {
		checkPolicy(password);
		var user = links.consume(token, Purpose.INVITE);
		if (user.getStatus() != UserStatus.INVITED) {
			throw UserTokenService.invalidToken();
		}
		user.activate(displayName.strip(), passwords.encode(password), clock.instant());
		users.flush();
		return loggedIn(user);
	}

	/** Checks an invitation link without using it: the invited email and the name the inviter typed. */
	public LinkCheckResponse checkInvitation(String token) {
		var user = links.peek(token, Purpose.INVITE);
		if (user.getStatus() != UserStatus.INVITED) {
			throw UserTokenService.invalidToken();
		}
		return new LinkCheckResponse(user.getEmail(), user.getDisplayName());
	}

	/** Checks a password reset link without using it. */
	public LinkCheckResponse checkReset(String token) {
		var user = links.peek(token, Purpose.RESET);
		if (user.getStatus() != UserStatus.ACTIVE) {
			throw UserTokenService.invalidToken();
		}
		return new LinkCheckResponse(user.getEmail(), user.getDisplayName());
	}

	/**
	 * Sends a reset link if {@code email} belongs to an ACTIVE user. Says nothing either way: the caller always gets
	 * the same 202, and the email goes out in the background after commit.
	 */
	@Transactional
	public void forgotPassword(String email) {
		users.findByEmail(Emails.normalize(email))
			.filter(user -> user.getStatus() == UserStatus.ACTIVE)
			.ifPresent(user -> outbox.sendAfterCommit(emails.passwordReset(user, links.issue(user, Purpose.RESET))));
	}

	/** Sets a new password from a reset link; every earlier login token stops working (A7). */
	@Transactional
	public void resetPassword(String token, String password) {
		checkPolicy(password);
		var user = links.consume(token, Purpose.RESET);
		if (user.getStatus() != UserStatus.ACTIVE) {
			throw UserTokenService.invalidToken();
		}
		user.changePassword(passwords.encode(password), clock.instant());
		users.flush();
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

	/**
	 * Changes the password and returns a new token; every earlier token stops working (A7). A user who signs in only
	 * with Google has no password to change (422 {@code no-password}); "Forgot password" sets their first one.
	 */
	@Transactional
	public TokenResponse changePassword(long userId, String currentPassword, String newPassword) {
		var user = find(userId);
		if (!user.hasPassword()) {
			throw new BusinessRuleException("no-password", "No password set",
					"This account signs in with Google and has no password. Use \"Forgot password\" to set one.");
		}
		requireCurrentPassword(user, currentPassword);
		checkPolicy(newPassword);
		user.changePassword(passwords.encode(newPassword), clock.instant());
		users.flush();
		return newToken(user);
	}

	// --- Google sign-in (v1.3, DESIGN.md §5.4) -------------------------------------------------------------------------

	public ProvidersResponse providers() {
		if (!googleProperties.enabled()) {
			return new ProvidersResponse(null);
		}
		return new ProvidersResponse(new GoogleProvider(googleProperties.clientId(),
				googleProperties.authorizationUri().toString(), googleRedirectUri));
	}

	/**
	 * Signs in the user who linked this Google account. Matched by Google's {@code sub} only, never by email: an
	 * unlinked Google account is 401 {@code google-not-linked}, a linked user who is not ACTIVE the usual
	 * {@code invalid-credentials}.
	 */
	@Transactional
	public LoginResponse loginWithGoogle(String code, String codeVerifier, String nonce) {
		requireGoogle();
		var identity = google.exchange(code, codeVerifier, nonce);
		var user = users.findByGoogleSubject(identity.subject())
			.orElseThrow(() -> new UnauthorizedException("google-not-linked", "Google account not connected",
					"No Ledger account is connected to this Google account. Sign in with your password and connect "
							+ "Google under My account."));
		if (user.getStatus() != UserStatus.ACTIVE) {
			throw invalidCredentials();
		}
		return loggedIn(user);
	}

	/**
	 * An invited user accepts with Google instead of a password: the invitation link proves they control the invited
	 * mailbox, so the Google account they sign in with is linked (A9) and the user becomes ACTIVE (A8). Google is asked
	 * before the link is used up, so a failed Google step doesn't burn the link.
	 */
	@Transactional
	public LoginResponse activateWithGoogle(String token, String displayName, String code, String codeVerifier,
			String nonce) {
		requireGoogle();
		checkInvitation(token);
		var identity = google.exchange(code, codeVerifier, nonce);
		requireUnlinked(identity);
		var user = links.consume(token, Purpose.INVITE);
		if (user.getStatus() != UserStatus.INVITED) {
			throw UserTokenService.invalidToken();
		}
		user.activateWithGoogle(displayName.strip(), identity.subject(), clock.instant());
		users.flush();
		return loggedIn(user);
	}

	/**
	 * Links a Google account to the signed-in user (A9, A10). The current password is checked before the code is
	 * exchanged, so a mistyped password can be retried with the same code.
	 */
	@Transactional
	public MeResponse connectGoogle(long userId, String code, String codeVerifier, String nonce,
			String currentPassword) {
		requireGoogle();
		var user = find(userId);
		if (user.isGoogleConnected()) {
			throw alreadyLinked("A Google account is already connected. Disconnect it first.");
		}
		requireCurrentPassword(user, currentPassword);
		var identity = google.exchange(code, codeVerifier, nonce);
		requireUnlinked(identity);
		user.linkGoogle(identity.subject());
		users.flush();
		return me(userId);
	}

	/**
	 * Unlinks Google (A10) and returns a new token; every earlier token stops working (A11). Refused for a user with no
	 * password, who would be left unable to sign in (A8). Doing it twice is harmless.
	 */
	@Transactional
	public TokenResponse disconnectGoogle(long userId, String currentPassword) {
		requireGoogle();
		var user = find(userId);
		if (!user.hasPassword()) {
			throw new BusinessRuleException("last-sign-in-method", "Google is the only way to sign in",
					"Set a password first (use \"Forgot password\"), then disconnect Google.");
		}
		requireCurrentPassword(user, currentPassword);
		if (user.isGoogleConnected()) {
			user.unlinkGoogle(clock.instant());
			users.flush();
		}
		return newToken(user);
	}

	private void requireGoogle() {
		if (!googleProperties.enabled()) {
			throw new GoogleSignInDisabledException();
		}
	}

	private void requireUnlinked(GoogleIdentityClient.GoogleIdentity identity) {
		if (users.existsByGoogleSubject(identity.subject())) {
			throw alreadyLinked("This Google account is already connected to another Ledger account.");
		}
	}

	private static ConflictException alreadyLinked(String detail) {
		return new ConflictException("google-already-linked", "Google account already connected", detail);
	}

	private void requireCurrentPassword(AppUser user, String currentPassword) {
		if (!user.hasPassword() || !passwords.matches(currentPassword, user.getPasswordHash())) {
			throw new BusinessRuleException("wrong-password", "Current password is incorrect",
					"The current password is incorrect.");
		}
	}

	private static UnauthorizedException invalidCredentials() {
		return new UnauthorizedException("invalid-credentials", "Invalid email or password",
				"The email or password is incorrect, or the account cannot log in.");
	}

	private TokenResponse newToken(AppUser user) {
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

	/** Every successful login ends here (password, Google, or accepting an invitation either way). */
	private LoginResponse loggedIn(AppUser user) {
		users.recordLogin(user.getId(), clock.instant());
		var token = tokens.issue(user);
		return new LoginResponse(token.token(), token.expiresAt(), UserResponse.from(user), businessesOf(user));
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
