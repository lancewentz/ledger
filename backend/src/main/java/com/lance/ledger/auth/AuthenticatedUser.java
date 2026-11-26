package com.lance.ledger.auth;

import java.util.Collection;

import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * The user behind the current request, built from a valid JWT after the per-request checks in
 * {@link UserJwtAuthenticationConverter} (A7). Roles in businesses are not here: they are looked up per request.
 */
public record AuthenticatedUser(long id, String email, boolean systemAdmin) {

	/** The authenticated user of the current thread, or 401 if there is none. */
	public static AuthenticatedUser current() {
		var authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
			return user;
		}
		throw new AuthenticationCredentialsNotFoundException("No authenticated user");
	}

	/** The Spring Security authentication carrying an {@link AuthenticatedUser}; the credentials are the JWT. */
	public static final class Token extends AbstractAuthenticationToken {

		private final AuthenticatedUser user;
		private final transient Jwt jwt;

		public Token(AuthenticatedUser user, Jwt jwt, Collection<? extends GrantedAuthority> authorities) {
			super(authorities);
			this.user = user;
			this.jwt = jwt;
			setAuthenticated(true);
		}

		@Override
		public AuthenticatedUser getPrincipal() {
			return user;
		}

		@Override
		public Jwt getCredentials() {
			return jwt;
		}

		@Override
		public String getName() {
			return Long.toString(user.id());
		}

	}

}
