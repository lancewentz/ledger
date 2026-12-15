package com.lance.ledger.auth;

import java.time.Duration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Google sign-in wiring (DESIGN.md §5.4, v1.3). The client exists even when sign-in is off; the service checks. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GoogleProperties.class)
class GoogleConfig {

	private static final Duration TIMEOUT = Duration.ofSeconds(10);

	@Bean
	GoogleIdentityClient googleIdentityClient(GoogleProperties google, MailProperties mail) {
		var requests = new SimpleClientHttpRequestFactory();
		requests.setConnectTimeout(TIMEOUT);
		requests.setReadTimeout(TIMEOUT);
		return new HttpGoogleIdentityClient(google, redirectUri(mail), RestClient.builder().requestFactory(requests).build());
	}

	/** {@code <front end>/auth/google/callback}, from configuration, never from a request. */
	static String redirectUri(MailProperties mail) {
		return mail.baseUrl() + GoogleProperties.CALLBACK_PATH;
	}

}
