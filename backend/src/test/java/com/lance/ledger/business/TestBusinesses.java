package com.lance.ledger.business;

import java.util.UUID;
import java.util.function.Function;

import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import com.lance.ledger.auth.TestAuth;

/**
 * Test helpers for business isolation. Each test creates its own business, so it never sees another test's rows.
 * <p>
 * Raw SQL on accounting tables must run with a business in scope <em>and</em> inside a Spring transaction (for example
 * {@code tx.execute(...)} after {@link #enter}): only then does the transaction manager set {@code app.business_id},
 * without which row-level security hides every row.
 */
public final class TestBusinesses {

	private static final String ADMIN_PASSWORD_HASH = new BCryptPasswordEncoder(4).encode(TestAuth.PASSWORD);

	private TestBusinesses() {
	}

	/**
	 * A new active business with its own active business admin (a business always has one, A4; see
	 * {@link #adminOf}). One statement, so the deferred A4 trigger sees business and membership together.
	 */
	public static long create(JdbcTemplate jdbc) {
		var suffix = UUID.randomUUID().toString().substring(0, 8);
		return jdbc.queryForObject("""
				WITH b AS (INSERT INTO business (name) VALUES (?) RETURNING id),
				     u AS (INSERT INTO app_user (email, password_hash, display_name, status)
				           VALUES (?, ?, 'Test business admin', 'ACTIVE') RETURNING id),
				     m AS (INSERT INTO business_membership (business_id, user_id, role)
				           SELECT b.id, u.id, 'BUSINESS_ADMIN' FROM b, u)
				SELECT id FROM b""", Long.class, "Test business " + suffix, "admin-" + suffix + "@test.local",
				ADMIN_PASSWORD_HASH);
	}

	/** The business admin {@link #create} made (the earliest business-admin membership). */
	public static long adminOf(JdbcTemplate jdbc, long businessId) {
		return jdbc.queryForObject("""
				SELECT user_id FROM business_membership WHERE business_id = ? AND role = 'BUSINESS_ADMIN'
				 ORDER BY id LIMIT 1""", Long.class, businessId);
	}

	/** Adds an existing user to a business with {@code role}. */
	public static void addMember(JdbcTemplate jdbc, long businessId, long userId, MembershipRole role) {
		jdbc.update("INSERT INTO business_membership (business_id, user_id, role) VALUES (?, ?, ?)", businessId, userId,
				role.name());
	}

	/** Base path of the business-scoped API, e.g. {@code /api/v1/businesses/7}. */
	public static String path(long businessId) {
		return "/api/v1/businesses/" + businessId;
	}

	/** Puts {@code businessId} in scope on this thread, as the access check does for a request. Pair with {@link #exit}. */
	public static void enter(long businessId) {
		BusinessContext.set(businessId);
	}

	public static void exit() {
		BusinessContext.clear();
	}

	/**
	 * A {@link JdbcTemplate} connected as the database owner, outside the application pool: it is not switched to
	 * {@code ledger_app}, so row-level security does not apply. For checking what is really stored. Close the returned
	 * data source's connection with {@link SingleConnectionDataSource#destroy()} when done.
	 */
	public static SingleConnectionDataSource ownerDataSource(JdbcConnectionDetails db) {
		return new SingleConnectionDataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword(), true);
	}

	/** Shortcut for a one-off owner query; see {@link #ownerDataSource}. */
	public static <T> T asOwner(JdbcConnectionDetails db, Function<JdbcTemplate, T> work) {
		var dataSource = ownerDataSource(db);
		try {
			return work.apply(new JdbcTemplate(dataSource));
		}
		finally {
			dataSource.destroy();
		}
	}

}
