package com.lance.ledger.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.auth.UserToken.Purpose;
import com.lance.ledger.common.BusinessRuleException;

/**
 * One-time email links (DESIGN.md §5.4): 32 random bytes, URL-safe; only the SHA-256 hash is stored. A link works
 * once, before it expires ({@link #INVITE_VALIDITY}, {@link #RESET_VALIDITY}), and only while it is the user's newest
 * link of its purpose. Every way a link can be bad is the same 422 {@code invalid-token}.
 */
@Service
public class UserTokenService {

	static final Duration INVITE_VALIDITY = Duration.ofDays(7);
	static final Duration RESET_VALIDITY = Duration.ofHours(1);

	private static final int TOKEN_BYTES = 32;

	private final UserTokenRepository tokens;
	private final AppUserRepository users;
	private final Clock clock;
	private final SecureRandom random = new SecureRandom();

	public UserTokenService(UserTokenRepository tokens, AppUserRepository users, Clock clock) {
		this.tokens = tokens;
		this.users = users;
		this.clock = clock;
	}

	/** A new link token for {@code user}; earlier unused tokens of the same purpose stop working. */
	@Transactional(propagation = Propagation.MANDATORY)
	String issue(AppUser user, Purpose purpose) {
		var now = clock.instant();
		tokens.supersede(user.getId(), purpose, now);
		var bytes = new byte[TOKEN_BYTES];
		random.nextBytes(bytes);
		var token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		var validity = purpose == Purpose.INVITE ? INVITE_VALIDITY : RESET_VALIDITY;
		tokens.save(new UserToken(user.getId(), purpose, hash(token), now, now.plus(validity)));
		return token;
	}

	/** Uses up a link and returns its user, or throws 422 {@code invalid-token}. Locks the token row while doing so. */
	@Transactional(propagation = Propagation.MANDATORY)
	AppUser consume(String token, Purpose purpose) {
		var now = clock.instant();
		var stored = tokens.findByTokenHash(hash(token))
			.filter(t -> t.getPurpose() == purpose && t.isUsable(now))
			.orElseThrow(UserTokenService::invalidToken);
		stored.markUsed(now);
		return users.findById(stored.getUserId()).orElseThrow(UserTokenService::invalidToken);
	}

	/**
	 * The user a link belongs to, without using the link up, or throws 422 {@code invalid-token}. Lets a page check a
	 * link before the user fills in a form; {@link #consume} still decides when the form is sent.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	AppUser peek(String token, Purpose purpose) {
		var now = clock.instant();
		var stored = tokens.peekByTokenHash(hash(token))
			.filter(t -> t.getPurpose() == purpose && t.isUsable(now))
			.orElseThrow(UserTokenService::invalidToken);
		return users.findById(stored.getUserId()).orElseThrow(UserTokenService::invalidToken);
	}

	static BusinessRuleException invalidToken() {
		return new BusinessRuleException("invalid-token", "Invalid or expired link",
				"This link is invalid, has expired, or has already been used. Ask for a new one.");
	}

	static String hash(String token) {
		try {
			var digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is always available", ex);
		}
	}

}
