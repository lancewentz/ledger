package com.lance.ledger.auth;

/**
 * Sends email. {@link SmtpMailer} in the application; tests replace it with a recorder, so no test needs an SMTP
 * server. Callers go through {@link MailOutbox}, which sends only after the transaction commits.
 */
public interface Mailer {

	void send(OutgoingEmail email);

}
