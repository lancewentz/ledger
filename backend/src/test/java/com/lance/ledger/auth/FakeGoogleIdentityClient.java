package com.lance.ledger.auth;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Google client every test context uses instead of calling Google (registered in
 * {@code TestcontainersConfiguration}). A test registers who "signs in" and gets a one-time code for it; any other code
 * fails as a real failed exchange would. The real client is tested on its own in {@code HttpGoogleIdentityClientTests}.
 */
public class FakeGoogleIdentityClient implements GoogleIdentityClient {

	private final Map<String, GoogleIdentity> codes = new ConcurrentHashMap<>();

	/** A single-use code that signs in as a new, unique Google account. */
	public String codeForNewAccount() {
		return codeFor(newSubject());
	}

	/** A single-use code that signs in as the Google account {@code subject}. */
	public String codeFor(String subject) {
		var code = "code-" + UUID.randomUUID();
		codes.put(code, new GoogleIdentity(subject, subject + "@gmail.test", "Google " + subject));
		return code;
	}

	public static String newSubject() {
		return "g" + UUID.randomUUID().toString().replace("-", "");
	}

	/** The subject a code from {@link #codeFor} signs in as, without using it up. */
	public String subjectOf(String code) {
		return codes.get(code).subject();
	}

	@Override
	public GoogleIdentity exchange(String code, String codeVerifier, String nonce) {
		var identity = codes.remove(code);
		if (identity == null) {
			throw GoogleIdentityClient.failed();
		}
		return identity;
	}

}
