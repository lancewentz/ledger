package com.lance.ledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import com.lance.ledger.common.UnauthorizedException;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * The real Google client (DESIGN.md §5.4) against a local stub of Google's token and key endpoints, with its own RSA
 * key: the code exchange request, and every ID token check.
 */
class HttpGoogleIdentityClientTests {

	private static final String CLIENT_ID = "client-1.apps.googleusercontent.com";
	private static final String REDIRECT_URI = "http://localhost:5173/auth/google/callback";
	private static final String NONCE = "nonce-123";

	private RSAKey key;
	private HttpServer server;
	private volatile int tokenStatus = 200;
	private volatile String tokenBody;
	private volatile Map<String, String> lastForm;
	private HttpGoogleIdentityClient client;

	@BeforeEach
	void stubGoogle() throws Exception {
		key = new RSAKeyGenerator(2048).keyID("k1").generate();
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/token", this::token);
		server.createContext("/certs", exchange -> respond(exchange, 200, new JWKSet(key.toPublicJWK()).toString()));
		server.start();
		var base = "http://127.0.0.1:" + server.getAddress().getPort();
		var properties = new GoogleProperties(CLIENT_ID, "secret-1", URI.create(base + "/auth"),
				URI.create(base + "/token"), URI.create(base + "/certs"),
				List.of("https://accounts.google.com", "accounts.google.com"));
		client = new HttpGoogleIdentityClient(properties, REDIRECT_URI, RestClient.create());
	}

	@AfterEach
	void stopGoogle() {
		server.stop(0);
	}

	@Test
	void exchangesTheCodeWithVerifierAndSecretAndReturnsTheVerifiedIdentity() throws Exception {
		tokenBody = tokenResponse(idToken(claims -> { }));

		var identity = client.exchange("the-code", "the-verifier", NONCE);

		assertThat(identity).isEqualTo(
				new GoogleIdentityClient.GoogleIdentity("1234567890", "pat@example.com", "Pat Example"));
		assertThat(lastForm).containsEntry("grant_type", "authorization_code")
			.containsEntry("code", "the-code")
			.containsEntry("code_verifier", "the-verifier")
			.containsEntry("redirect_uri", REDIRECT_URI)
			.containsEntry("client_id", CLIENT_ID)
			.containsEntry("client_secret", "secret-1");
	}

	@Test
	void acceptsTheIssuerWithoutScheme() throws Exception {
		tokenBody = tokenResponse(idToken(claims -> claims.issuer("accounts.google.com")));

		assertThat(client.exchange("c", "v", NONCE).subject()).isEqualTo("1234567890");
	}

	@Test
	void rejectsAnotherAudience() throws Exception {
		tokenBody = tokenResponse(idToken(claims -> claims.audience("someone-elses-client")));
		assertFails();
	}

	@Test
	void rejectsAnotherIssuer() throws Exception {
		tokenBody = tokenResponse(idToken(claims -> claims.issuer("https://evil.example")));
		assertFails();
	}

	@Test
	void rejectsAnotherNonce() throws Exception {
		tokenBody = tokenResponse(idToken(claims -> claims.claim("nonce", "replayed")));
		assertFails();
	}

	@Test
	void rejectsAnExpiredToken() throws Exception {
		var past = Instant.now().minusSeconds(600);
		tokenBody = tokenResponse(idToken(claims -> claims.issueTime(Date.from(past.minusSeconds(3600)))
			.expirationTime(Date.from(past))));
		assertFails();
	}

	@Test
	void rejectsAnUnverifiedEmail() throws Exception {
		tokenBody = tokenResponse(idToken(claims -> claims.claim("email_verified", false)));
		assertFails();
	}

	@Test
	void rejectsATokenSignedWithAnotherKey() throws Exception {
		var otherKey = new RSAKeyGenerator(2048).keyID("k1").generate();
		tokenBody = tokenResponse(sign(otherKey, claims -> { }));
		assertFails();
	}

	@Test
	void rejectsAFailedCodeExchange() {
		tokenStatus = 400;
		tokenBody = "{\"error\": \"invalid_grant\"}";
		assertFails();
	}

	@Test
	void rejectsAResponseWithoutIdTokenOrNotJson() {
		tokenBody = "{\"access_token\": \"a\"}";
		assertFails();
		tokenBody = "not json";
		assertFails();
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	private void assertFails() {
		assertThatThrownBy(() -> client.exchange("c", "v", NONCE)).isInstanceOf(UnauthorizedException.class)
			.extracting(ex -> ((UnauthorizedException) ex).toProblemDetail().getType().toString())
			.isEqualTo("https://ledger.example/problems/google-sign-in-failed");
	}

	private String idToken(Consumer<JWTClaimsSet.Builder> change) throws JOSEException {
		return sign(key, change);
	}

	private static String sign(RSAKey signingKey, Consumer<JWTClaimsSet.Builder> change) throws JOSEException {
		var now = Instant.now();
		var claims = new JWTClaimsSet.Builder().issuer("https://accounts.google.com")
			.audience(CLIENT_ID)
			.subject("1234567890")
			.issueTime(Date.from(now))
			.expirationTime(Date.from(now.plusSeconds(3600)))
			.claim("nonce", NONCE)
			.claim("email", "pat@example.com")
			.claim("email_verified", true)
			.claim("name", "Pat Example");
		change.accept(claims);
		var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(),
				claims.build());
		jwt.sign(new RSASSASigner(signingKey));
		return jwt.serialize();
	}

	private static String tokenResponse(String idToken) {
		return "{\"access_token\": \"a\", \"token_type\": \"Bearer\", \"id_token\": \"" + idToken + "\"}";
	}

	private void token(HttpExchange exchange) throws IOException {
		var form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		lastForm = Arrays.stream(form.split("&"))
			.map(pair -> pair.split("=", 2))
			.collect(Collectors.toMap(pair -> decode(pair[0]), pair -> pair.length > 1 ? decode(pair[1]) : ""));
		respond(exchange, tokenStatus, tokenBody);
	}

	private static String decode(String value) {
		return URLDecoder.decode(value, StandardCharsets.UTF_8);
	}

	private static void respond(HttpExchange exchange, int status, String body) throws IOException {
		var bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().set("Content-Type", "application/json");
		exchange.sendResponseHeaders(status, bytes.length);
		try (var out = exchange.getResponseBody()) {
			out.write(bytes);
		}
	}

}
