package com.lance.ledger.auth;

import java.util.List;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;

/**
 * Turns a JWT whose signature and expiry are valid into an {@link AuthenticatedUser}, after checking the user in the
 * database on every request (A7): the user must still exist and be {@code ACTIVE}, and the token must carry the
 * user's current credentials version. Anything else is a 401. System admins get {@value #SYSTEM_ADMIN}.
 */
@Component
class UserJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

	static final String SYSTEM_ADMIN = "ROLE_SYSTEM_ADMIN";

	private final AppUserRepository users;

	UserJwtAuthenticationConverter(AppUserRepository users) {
		this.users = users;
	}

	@Override
	public AbstractAuthenticationToken convert(Jwt jwt) {
		var userId = userId(jwt);
		var user = userId == null ? null : users.findById(userId).orElse(null);
		if (user == null || user.getStatus() != UserStatus.ACTIVE) {
			throw new InvalidBearerTokenException("The token's user is unknown or not active");
		}
		if (!(jwt.getClaims().get(TokenService.CREDENTIALS_CLAIM) instanceof Number version)
				|| version.longValue() != user.getCredentialsChangedAt().toEpochMilli()) {
			throw new InvalidBearerTokenException("The token was issued before the password last changed");
		}
		List<SimpleGrantedAuthority> authorities = user.isSystemAdmin()
				? List.of(new SimpleGrantedAuthority(SYSTEM_ADMIN)) : List.of();
		return new AuthenticatedUser.Token(new AuthenticatedUser(user.getId(), user.getEmail(), user.isSystemAdmin()),
				jwt, authorities);
	}

	private static Long userId(Jwt jwt) {
		try {
			return jwt.getSubject() == null ? null : Long.valueOf(jwt.getSubject());
		}
		catch (NumberFormatException ex) {
			return null;
		}
	}

}
