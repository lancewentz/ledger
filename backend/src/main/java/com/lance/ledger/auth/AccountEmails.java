package com.lance.ledger.auth;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import org.springframework.stereotype.Component;

/** The texts of the account emails (DESIGN.md §5.4). Links point to the front end, which posts the token to the API. */
@Component
class AccountEmails {

	private final MailProperties properties;

	AccountEmails(MailProperties properties) {
		this.properties = properties;
	}

	/** To an invited user: a link to set a name and password. {@code invitedTo} names the business or role. */
	OutgoingEmail invitation(AppUser user, String invitedTo, String token) {
		return new OutgoingEmail(user.getEmail(), "You're invited to Ledger", """
				Hello %s,

				You have been invited to Ledger: %s.

				Set your password to activate your account:
				%s

				This link works once and expires in %d days. If you weren't expecting this, you can ignore this email.
				""".formatted(user.getDisplayName(), invitedTo, link("/activate", token),
				UserTokenService.INVITE_VALIDITY.toDays()));
	}

	/** To an existing user added to another business: no link needed, they already have a login. */
	OutgoingEmail addedToBusiness(AppUser user, String businessName) {
		return new OutgoingEmail(user.getEmail(), "You now have access to " + businessName, """
				Hello %s,

				You have been added to %s in Ledger. Log in as usual to work in it:
				%s
				""".formatted(user.getDisplayName(), businessName, properties.baseUrl() + "/"));
	}

	OutgoingEmail passwordReset(AppUser user, String token) {
		return new OutgoingEmail(user.getEmail(), "Reset your Ledger password", """
				Hello %s,

				Someone asked to reset the password of your Ledger account. To choose a new password, open:
				%s

				This link works once and expires in %d minutes. If you didn't ask for this, you can ignore this email;
				your password stays the same.
				""".formatted(user.getDisplayName(), link("/reset-password", token),
				UserTokenService.RESET_VALIDITY.toMinutes()));
	}

	private String link(String path, String token) {
		return properties.baseUrl() + path + "?token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
	}

}
