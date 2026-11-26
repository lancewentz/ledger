package com.lance.ledger.auth;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Queues an email until the current transaction commits, so a rolled-back invitation or reset never sends a link
 * that doesn't work. Outside a transaction it sends at once.
 */
@Component
public class MailOutbox {

	private final Mailer mailer;

	MailOutbox(Mailer mailer) {
		this.mailer = mailer;
	}

	public void sendAfterCommit(OutgoingEmail email) {
		if (!TransactionSynchronizationManager.isSynchronizationActive()) {
			mailer.send(email);
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				mailer.send(email);
			}
		});
	}

}
