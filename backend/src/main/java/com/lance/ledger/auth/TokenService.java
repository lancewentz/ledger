package com.lance.ledger.auth;

import java.time.Clock;
import java.time.Instant;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/**
 * Issues login tokens (DESIGN.md §7). A token holds only the user id ({@code sub}), {@code iat}, {@code exp} and
 * {@value #CREDENTIALS_CLAIM}: the user's {@code credentials_changed_at} in epoch milliseconds. A password change moves
 * that value, so every earlier token stops matching (A7). Roles and statuses are never in the token.
 */
@Service
public class TokenService {

	static final String CREDENTIALS_CLAIM = "cv";

	/** A signed token and when it expires. */
	public record IssuedToken(String token, Instant expiresAt) {
	}

	private final JwtEncoder encoder;
	private final JwtProperties properties;
	private final Clock clock;

	public TokenService(JwtEncoder encoder, JwtProperties properties, Clock clock) {
		this.encoder = encoder;
		this.properties = properties;
		this.clock = clock;
	}

	public IssuedToken issue(AppUser user) {
		var now = clock.instant();
		var expiresAt = now.plus(properties.expiry());
		var claims = JwtClaimsSet.builder()
			.subject(user.getId().toString())
			.issuedAt(now)
			.expiresAt(expiresAt)
			.claim(CREDENTIALS_CLAIM, user.getCredentialsChangedAt().toEpochMilli())
			.build();
		var header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
		var jwt = encoder.encode(JwtEncoderParameters.from(header, claims));
		return new IssuedToken(jwt.getTokenValue(), expiresAt);
	}

}
