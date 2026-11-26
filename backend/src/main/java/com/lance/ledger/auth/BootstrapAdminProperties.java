package com.lance.ledger.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code ledger.bootstrap.*} ({@code LEDGER_BOOTSTRAP_ADMIN_EMAIL}, {@code LEDGER_BOOTSTRAP_ADMIN_NAME}): who becomes
 * the first system admin of an installation that has none (DESIGN.md §5.4). Blank email = off.
 */
@ConfigurationProperties("ledger.bootstrap")
public record BootstrapAdminProperties(String adminEmail, @DefaultValue("System Admin") String adminName) {
}
