package com.lance.ledger.auth;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code ledger.jwt.*}. {@code secret} signs tokens with HS256 and must be at least 32 bytes; when blank, a random key
 * is generated at startup (fine for development and tests, but tokens then stop working on restart). {@code expiry}
 * defaults to 8 hours (DESIGN.md §7).
 */
@ConfigurationProperties("ledger.jwt")
public record JwtProperties(String secret, @DefaultValue("8h") Duration expiry) {
}
