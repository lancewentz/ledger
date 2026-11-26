package com.lance.ledger.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The fake mail sender every test context uses instead of SMTP (registered in {@code TestcontainersConfiguration}). It
 * keeps every email, synchronously, and also logs it, so {@code spring-boot:test-run} shows activation links in the
 * console. Emails are addressed to unique test emails, so tests look up their own by recipient.
 */
public class RecordingMailer implements Mailer {

	private static final Logger log = LoggerFactory.getLogger(RecordingMailer.class);

	private static final Pattern TOKEN = Pattern.compile("[?&]token=([A-Za-z0-9_-]+)");

	private final List<OutgoingEmail> sent = new CopyOnWriteArrayList<>();

	@Override
	public void send(OutgoingEmail email) {
		log.info("Test mail to {}: {}\n{}", email.to(), email.subject(), email.body());
		sent.add(email);
	}

	public List<OutgoingEmail> sentTo(String email) {
		var normalized = Emails.normalize(email);
		return sent.stream().filter(e -> e.to().equals(normalized)).toList();
	}

	/** The most recent email to {@code email}; fails the test if there is none. */
	public OutgoingEmail lastTo(String email) {
		var mails = sentTo(email);
		assertThat(mails).as("emails sent to %s", email).isNotEmpty();
		return mails.getLast();
	}

	/** The one-time token in an email's link; fails the test if there is none. */
	public static String tokenIn(OutgoingEmail email) {
		var matcher = TOKEN.matcher(email.body());
		assertThat(matcher.find()).as("a token link in: %s", email.body()).isTrue();
		return matcher.group(1);
	}

}
