package com.lance.ledger.auth;

/** A plain-text email to one recipient. */
public record OutgoingEmail(String to, String subject, String body) {
}
