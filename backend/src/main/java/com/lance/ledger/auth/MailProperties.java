package com.lance.ledger.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code ledger.mail.*}: the sender address of every email, and the front end's base URL, which links in emails point
 * to ({@code <appBaseUrl>/activate?token=...}, {@code <appBaseUrl>/reset-password?token=...}). The SMTP server itself
 * is Spring Boot's {@code spring.mail.*}.
 */
@ConfigurationProperties("ledger.mail")
public record MailProperties(@DefaultValue("Ledger <no-reply@ledger.local>") String from,
		@DefaultValue("http://localhost:5173") String appBaseUrl) {

	/** The base URL without a trailing slash. */
	String baseUrl() {
		return appBaseUrl.endsWith("/") ? appBaseUrl.substring(0, appBaseUrl.length() - 1) : appBaseUrl;
	}

}
