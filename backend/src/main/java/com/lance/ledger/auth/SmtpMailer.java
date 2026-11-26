package com.lance.ledger.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * Sends through SMTP ({@code spring.mail.*}; Mailpit locally) on a background thread. Sending in the background keeps
 * SMTP latency out of the response, so {@code POST /auth/forgot-password} takes the same time whether or not the
 * account exists. A failure is logged, never shown to the caller; the email can be requested again. The log never
 * includes the body, which holds a one-time link.
 */
@Component
class SmtpMailer implements Mailer {

	private static final Logger log = LoggerFactory.getLogger(SmtpMailer.class);

	private final JavaMailSender sender;
	private final TaskExecutor executor;
	private final MailProperties properties;

	SmtpMailer(JavaMailSender sender, @Qualifier("applicationTaskExecutor") TaskExecutor executor,
			MailProperties properties) {
		this.sender = sender;
		this.executor = executor;
		this.properties = properties;
	}

	@Override
	public void send(OutgoingEmail email) {
		var message = new SimpleMailMessage();
		message.setFrom(properties.from());
		message.setTo(email.to());
		message.setSubject(email.subject());
		message.setText(email.body());
		executor.execute(() -> {
			try {
				sender.send(message);
			}
			catch (MailException ex) {
				log.error("Could not send '{}' to {}: {}", email.subject(), email.to(), ex.getMessage());
			}
		});
	}

}
