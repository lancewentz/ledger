package com.lance.ledger.auth;

import java.text.ParseException;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.nimbusds.jose.util.JSONObjectUtils;

/**
 * The real Google client (DESIGN.md §5.4): exchanges the authorization code at Google's token endpoint with the client
 * secret and PKCE verifier, then checks the returned ID token: RS256 signature against Google's published keys,
 * issuer, audience (our client id), expiry (60 s clock skew), the nonce the browser sent, and a verified email. The
 * code, tokens and secret are never logged.
 */
class HttpGoogleIdentityClient implements GoogleIdentityClient {

	private static final Logger log = LoggerFactory.getLogger(HttpGoogleIdentityClient.class);

	private final GoogleProperties properties;
	private final String redirectUri;
	private final RestClient http;
	private final JwtDecoder idTokens;

	HttpGoogleIdentityClient(GoogleProperties properties, String redirectUri, RestClient http) {
		this.properties = properties;
		this.redirectUri = redirectUri;
		this.http = http;
		var decoder = NimbusJwtDecoder.withJwkSetUri(properties.jwkSetUri().toString())
			.jwsAlgorithm(SignatureAlgorithm.RS256)
			.build();
		decoder.setJwtValidator(validator(properties));
		this.idTokens = decoder;
	}

	private static OAuth2TokenValidator<Jwt> validator(GoogleProperties properties) {
		List<String> issuers = properties.issuers();
		String clientId = properties.clientId();
		return new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(),
				new JwtClaimValidator<Object>("iss", iss -> iss != null && issuers.contains(iss.toString())),
				new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.contains(clientId)),
				new JwtClaimValidator<Object>("exp", exp -> exp != null),
				new JwtClaimValidator<String>("sub", sub -> sub != null && !sub.isBlank()));
	}

	@Override
	public GoogleIdentity exchange(String code, String codeVerifier, String nonce) {
		var idToken = idTokenFor(code, codeVerifier);
		Jwt jwt;
		try {
			jwt = idTokens.decode(idToken);
		}
		catch (JwtException ex) {
			log.warn("Google ID token rejected: {}", ex.getMessage());
			throw GoogleIdentityClient.failed();
		}
		if (!nonce.equals(jwt.getClaimAsString("nonce"))) {
			log.warn("Google ID token rejected: nonce does not match");
			throw GoogleIdentityClient.failed();
		}
		if (!Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified"))) {
			log.warn("Google ID token rejected: email not verified");
			throw GoogleIdentityClient.failed();
		}
		return new GoogleIdentity(jwt.getSubject(), jwt.getClaimAsString("email"), jwt.getClaimAsString("name"));
	}

	private String idTokenFor(String code, String codeVerifier) {
		var form = new LinkedMultiValueMap<String, String>();
		form.add("grant_type", "authorization_code");
		form.add("code", code);
		form.add("code_verifier", codeVerifier);
		form.add("redirect_uri", redirectUri);
		form.add("client_id", properties.clientId());
		form.add("client_secret", properties.clientSecret());
		try {
			var body = http.post()
				.uri(properties.tokenUri())
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.accept(MediaType.APPLICATION_JSON)
				.body(form)
				.retrieve()
				.body(String.class);
			var idToken = body == null ? null : JSONObjectUtils.parse(body).get("id_token");
			if (idToken instanceof String token && !token.isBlank()) {
				return token;
			}
			log.warn("Google token response has no ID token");
		}
		catch (RestClientException ex) {
			// The message holds the status and Google's error code (e.g. invalid_grant), never the code we sent.
			log.warn("Google code exchange failed: {}", ex.getMessage());
		}
		catch (ParseException ex) {
			log.warn("Google token response is not JSON");
		}
		throw GoogleIdentityClient.failed();
	}

}
