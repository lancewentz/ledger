package com.lance.ledger.auth;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Stateless bearer-token security (DESIGN.md §7):
 * <ul>
 * <li>public: {@code POST /api/v1/auth/login}, {@code activate}, {@code forgot-password}, {@code reset-password}
 * (and the two link checks), the Google sign-in entry points ({@code GET providers}, {@code POST google/login},
 * {@code activate/google}), health, the OpenAPI spec and Swagger UI;</li>
 * <li>{@code /api/v1/admin/**}: system admins only (403 otherwise);</li>
 * <li>everything else: any authenticated user. Business endpoints then check membership per request (A1).</li>
 * </ul>
 * Authentication and authorization failures are handed to the MVC exception handlers, so they come back as the same
 * Problem Details as every other error.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ JwtProperties.class, MailProperties.class, BootstrapAdminProperties.class })
class SecurityConfig {

	private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

	private static final int MIN_SECRET_BYTES = 32;

	@Bean
	SecurityFilterChain apiSecurity(HttpSecurity http, UserJwtAuthenticationConverter converter,
			@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) throws Exception {
		AuthenticationEntryPoint unauthorized = (request, response, ex) -> resolver.resolveException(request,
				response, null, ex);
		AccessDeniedHandler forbidden = (request, response, ex) -> resolver.resolveException(request, response, null,
				ex);
		http.csrf(csrf -> csrf.disable()) // bearer tokens only, no cookies
			.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(auth -> auth
				.requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/activate",
						"/api/v1/auth/activate/check",
						"/api/v1/auth/forgot-password", "/api/v1/auth/reset-password", "/api/v1/auth/reset-password/check",
						"/api/v1/auth/google/login", "/api/v1/auth/activate/google")
				.permitAll()
				.requestMatchers(HttpMethod.GET, "/api/v1/auth/providers")
				.permitAll()
				.requestMatchers("/actuator/health", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**", "/error")
				.permitAll()
				.requestMatchers("/api/v1/admin/**").hasAuthority(UserJwtAuthenticationConverter.SYSTEM_ADMIN)
				.anyRequest().authenticated())
			.oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
				.authenticationEntryPoint(unauthorized)
				.accessDeniedHandler(forbidden))
			.exceptionHandling(e -> e.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden));
		return http.build();
	}

	@Bean
	SecretKey jwtSigningKey(JwtProperties properties) {
		byte[] secret;
		if (properties.secret() == null || properties.secret().isBlank()) {
			log.warn("ledger.jwt.secret (LEDGER_JWT_SECRET) is not set: using a random key, so login tokens stop "
					+ "working when the application restarts. Set it in every shared or deployed environment.");
			secret = new byte[MIN_SECRET_BYTES];
			new SecureRandom().nextBytes(secret);
		}
		else {
			secret = properties.secret().getBytes(StandardCharsets.UTF_8);
			if (secret.length < MIN_SECRET_BYTES) {
				throw new IllegalStateException("ledger.jwt.secret must be at least " + MIN_SECRET_BYTES
						+ " bytes for HS256; it is " + secret.length);
			}
		}
		return new SecretKeySpec(secret, "HmacSHA256");
	}

	@Bean
	JwtEncoder jwtEncoder(SecretKey jwtSigningKey) {
		return NimbusJwtEncoder.withSecretKey(jwtSigningKey).algorithm(MacAlgorithm.HS256).build();
	}

	@Bean
	JwtDecoder jwtDecoder(SecretKey jwtSigningKey) {
		return NimbusJwtDecoder.withSecretKey(jwtSigningKey).macAlgorithm(MacAlgorithm.HS256).build();
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

}
