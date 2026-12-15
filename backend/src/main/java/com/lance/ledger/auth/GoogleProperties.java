package com.lance.ledger.auth;

import java.net.URI;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code ledger.google.*}: sign in with Google (DESIGN.md §5.4, v1.3). On only when both {@code clientId} and
 * {@code clientSecret} are set; one without the other fails startup. The endpoints default to Google's and are
 * overridden only by tests.
 */
@ConfigurationProperties("ledger.google")
public record GoogleProperties(String clientId, String clientSecret,
		@DefaultValue("https://accounts.google.com/o/oauth2/v2/auth") URI authorizationUri,
		@DefaultValue("https://oauth2.googleapis.com/token") URI tokenUri,
		@DefaultValue("https://www.googleapis.com/oauth2/v3/certs") URI jwkSetUri,
		@DefaultValue({ "https://accounts.google.com", "accounts.google.com" }) List<String> issuers) {

	/** Where Google sends the browser back to, under the front end's base URL. */
	static final String CALLBACK_PATH = "/auth/google/callback";

	public GoogleProperties {
		if (isBlank(clientId) != isBlank(clientSecret)) {
			throw new IllegalStateException("Set both ledger.google.client-id (LEDGER_GOOGLE_CLIENT_ID) and "
					+ "ledger.google.client-secret (LEDGER_GOOGLE_CLIENT_SECRET) to turn on Google sign-in, or neither.");
		}
	}

	public boolean enabled() {
		return !isBlank(clientId);
	}

	/** Never print the secret. */
	@Override
	public String toString() {
		return "GoogleProperties[clientId=" + clientId + ", enabled=" + enabled() + "]";
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

}
