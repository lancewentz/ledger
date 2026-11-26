package com.lance.ledger.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Creates the first system admin at startup (DESIGN.md §5.4), so a new installation can be administered without ever
 * putting a password in configuration, migrations or logs. With {@code ledger.bootstrap.admin-email} set:
 * <ul>
 * <li>if no system admin exists (other than deactivated ones), that email is invited as system admin and gets an
 * activation link;</li>
 * <li>if that email is already a system admin who hasn't activated yet, a fresh link is sent (so restarting fixes an
 * expired link);</li>
 * <li>otherwise nothing happens, so restarts are harmless.</li>
 * </ul>
 */
@Component
class BootstrapAdmin implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(BootstrapAdmin.class);

	private final BootstrapAdminProperties properties;
	private final AppUserRepository users;
	private final UserService userService;
	private final Invitations invitations;
	private final TransactionTemplate tx;

	BootstrapAdmin(BootstrapAdminProperties properties, AppUserRepository users, UserService userService,
			Invitations invitations, PlatformTransactionManager transactionManager) {
		this.properties = properties;
		this.users = users;
		this.userService = userService;
		this.invitations = invitations;
		this.tx = new TransactionTemplate(transactionManager);
	}

	@Override
	public void run(ApplicationArguments args) {
		if (properties.adminEmail() == null || properties.adminEmail().isBlank()) {
			return;
		}
		tx.executeWithoutResult(status -> bootstrap(Emails.normalize(properties.adminEmail())));
	}

	private void bootstrap(String email) {
		var existing = users.findByEmail(email);
		if (existing.isPresent() && existing.get().isSystemAdmin()
				&& existing.get().getStatus() == UserStatus.INVITED) {
			invitations.resend(existing.get(), UserAdminService.SYSTEM_ADMIN_ROLE);
			log.info("Bootstrap system admin {} has not activated yet; sent a new activation link", email);
			return;
		}
		if (users.existsBySystemAdminTrueAndStatusNot(UserStatus.DEACTIVATED)) {
			return;
		}
		if (existing.isPresent()) {
			log.error("Cannot bootstrap system admin {}: the email already has an account that isn't a system admin. "
					+ "Set LEDGER_BOOTSTRAP_ADMIN_EMAIL to an unused email.", email);
			return;
		}
		var admin = userService.inviteSystemAdmin(email, properties.adminName().strip());
		invitations.notifyAdded(admin, UserAdminService.SYSTEM_ADMIN_ROLE);
		log.info("No system admin existed: invited {} as system admin; the activation link was emailed", email);
	}

}
