package com.lance.ledger.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Stand-in until authentication exists (Phase 5): every request acts as the {@code system} user, which is created on
 * first use. Its password hash is not a BCrypt hash, so it can never log in. Phase 5 replaces this bean with one that
 * reads the JWT principal.
 */
@Component
class PlaceholderCurrentUser implements CurrentUser {

	static final String USERNAME = "system";

	private final JdbcTemplate jdbc;
	private final TransactionTemplate newTx;
	private volatile Long id;

	PlaceholderCurrentUser(JdbcTemplate jdbc, PlatformTransactionManager txManager) {
		this.jdbc = jdbc;
		this.newTx = new TransactionTemplate(txManager);
		// Own transaction, so a rollback of the caller's work cannot undo the insert after its id is cached.
		this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	@Override
	public long id() {
		Long cached = id;
		if (cached == null) {
			cached = newTx.execute(s -> {
				jdbc.update("INSERT INTO app_user (username, password_hash, display_name) VALUES (?, '!', 'System') "
						+ "ON CONFLICT (username) DO NOTHING", USERNAME);
				return jdbc.queryForObject("SELECT id FROM app_user WHERE username = ?", Long.class, USERNAME);
			});
			id = cached;
		}
		return cached;
	}

}
