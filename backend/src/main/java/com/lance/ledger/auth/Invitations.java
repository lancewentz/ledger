package com.lance.ledger.auth;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.auth.UserToken.Purpose;
import com.lance.ledger.common.ConflictException;

/**
 * The emails that follow an invitation (DESIGN.md §5.4). An invited user gets a one-time activation link; an existing
 * active user added to another business gets a notification without a link. Emails go out only after the transaction
 * commits.
 */
@Service
public class Invitations {

	private final UserTokenService tokens;
	private final AccountEmails emails;
	private final MailOutbox outbox;

	public Invitations(UserTokenService tokens, AccountEmails emails, MailOutbox outbox) {
		this.tokens = tokens;
		this.emails = emails;
		this.outbox = outbox;
	}

	/**
	 * After {@code user} was added to something ({@code invitedTo}, e.g. a business name): an activation link if the
	 * user is still invited (a new link supersedes an older one), otherwise a notification.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void notifyAdded(AppUser user, String invitedTo) {
		if (user.getStatus() == UserStatus.INVITED) {
			sendActivationLink(user, invitedTo);
		}
		else {
			outbox.sendAfterCommit(emails.addedToBusiness(user, invitedTo));
		}
	}

	/** A fresh activation link for a user who hasn't activated yet; 409 {@code not-invited} otherwise. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void resend(AppUser user, String invitedTo) {
		if (user.getStatus() != UserStatus.INVITED) {
			throw new ConflictException("not-invited", "User is not waiting for an invitation",
					user.getEmail() + " has already activated the account (or is deactivated), so there is no "
							+ "invitation to resend.");
		}
		sendActivationLink(user, invitedTo);
	}

	private void sendActivationLink(AppUser user, String invitedTo) {
		var token = tokens.issue(user, Purpose.INVITE);
		outbox.sendAfterCommit(emails.invitation(user, invitedTo, token));
	}

}
