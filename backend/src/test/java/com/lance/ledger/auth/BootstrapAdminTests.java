package com.lance.ledger.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import com.lance.ledger.TestcontainersConfiguration;

/**
 * The first system admin (DESIGN.md §5.4, Phase 5c). The properties give this class its own application context, and
 * so its own empty database, in which no system admin exists until the bootstrap runs at startup. The tests build on
 * each other in order.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = { "ledger.bootstrap.admin-email= Boot.Admin@Example.test ",
		"ledger.bootstrap.admin-name=Bea Boot" })
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class BootstrapAdminTests {

	private static final String EMAIL = "boot.admin@example.test";

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	RecordingMailer mailer;

	@Autowired
	BootstrapAdmin bootstrap;

	@Autowired
	AppUserRepository users;

	@Autowired
	UserService userService;

	@Autowired
	Invitations invitations;

	@Autowired
	PlatformTransactionManager transactionManager;

	@Test
	@Order(1)
	void startupInvitedTheConfiguredEmailAsTheOnlySystemAdmin() {
		var admins = jdbc.queryForList("SELECT email || ' ' || display_name || ' ' || status FROM app_user "
				+ "WHERE system_admin", String.class);

		assertThat(admins).containsExactly(EMAIL + " Bea Boot INVITED");
		assertThat(mailer.sentTo(EMAIL)).hasSize(1);
		assertThat(mailer.lastTo(EMAIL).body()).contains("system administrator", "/activate?token=");
	}

	@Test
	@Order(2)
	void restartingBeforeActivationSendsAFreshLink() {
		var first = RecordingMailer.tokenIn(mailer.lastTo(EMAIL));

		restart();

		assertThat(mailer.sentTo(EMAIL)).hasSize(2);
		assertThat(RecordingMailer.tokenIn(mailer.lastTo(EMAIL))).isNotEqualTo(first);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE system_admin", Long.class)).isOne();
	}

	@Test
	@Order(3)
	void restartingAfterActivationDoesNothing() {
		jdbc.update("UPDATE app_user SET status = 'ACTIVE', password_hash = 'x' WHERE email = ?", EMAIL);

		restart();
		new BootstrapAdmin(new BootstrapAdminProperties("someone.else@example.test", "Other"), users, userService,
				invitations, transactionManager).run(new DefaultApplicationArguments());

		assertThat(mailer.sentTo(EMAIL)).hasSize(2);
		assertThat(mailer.sentTo("someone.else@example.test")).isEmpty();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE system_admin", Long.class)).isOne();
	}

	private void restart() {
		bootstrap.run(new DefaultApplicationArguments());
	}

}
