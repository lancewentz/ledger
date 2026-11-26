package com.lance.ledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Unit tests for sending: the SMTP message, failures that must not reach the caller, and send-after-commit. */
class MailDeliveryTests {

	JavaMailSender sender = mock(JavaMailSender.class);
	SmtpMailer smtp = new SmtpMailer(sender, new SyncTaskExecutor(),
			new MailProperties("Ledger <no-reply@ledger.test>", "https://app.ledger.test/"));

	@Test
	void smtpMessageHasSenderRecipientSubjectAndBody() {
		smtp.send(new OutgoingEmail("a@b.test", "Subject", "Body"));

		var captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
		verify(sender).send(captor.capture());
		var message = captor.getValue();
		assertThat(message.getFrom()).isEqualTo("Ledger <no-reply@ledger.test>");
		assertThat(message.getTo()).containsExactly("a@b.test");
		assertThat(message.getSubject()).isEqualTo("Subject");
		assertThat(message.getText()).isEqualTo("Body");
	}

	@Test
	void anSmtpFailureIsLoggedNotThrown() {
		doThrow(new MailSendException("SMTP down")).when(sender).send(any(SimpleMailMessage.class));

		assertThatNoException().isThrownBy(() -> smtp.send(new OutgoingEmail("a@b.test", "S", "B")));
	}

	@Test
	void linksUseTheBaseUrlWithoutADoubleSlash() {
		var emails = new AccountEmails(new MailProperties("x", "https://app.ledger.test/"));
		var user = AppUser.invited("a@b.test", "Ann", false, java.time.Instant.now());

		assertThat(emails.invitation(user, "Acme", "tok_en-1").body())
			.contains("https://app.ledger.test/activate?token=tok_en-1");
		assertThat(emails.passwordReset(user, "abc").body()).contains("https://app.ledger.test/reset-password?token=abc");
	}

	@Test
	void outboxSendsOnlyAfterCommit() {
		var sent = new ArrayList<OutgoingEmail>();
		var outbox = new MailOutbox(sent::add);
		var email = new OutgoingEmail("a@b.test", "S", "B");

		TransactionSynchronizationManager.initSynchronization();
		try {
			outbox.sendAfterCommit(email);
			assertThat(sent).isEmpty();

			var synchronizations = TransactionSynchronizationManager.getSynchronizations();
			synchronizations.forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
			assertThat(sent).as("nothing sent on rollback").isEmpty();

			synchronizations.forEach(TransactionSynchronization::afterCommit);
			assertThat(sent).containsExactly(email);
		}
		finally {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	@Test
	void outboxSendsAtOnceOutsideATransaction() {
		var sent = new ArrayList<OutgoingEmail>();
		var email = new OutgoingEmail("a@b.test", "S", "B");

		new MailOutbox(sent::add).sendAfterCommit(email);

		assertThat(sent).containsExactly(email);
	}

}
