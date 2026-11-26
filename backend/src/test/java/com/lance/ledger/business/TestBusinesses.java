package com.lance.ledger.business;

import java.util.UUID;
import java.util.function.Function;

import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * Test helpers for business isolation. Each test creates its own business, so it never sees another test's rows.
 * <p>
 * Raw SQL on accounting tables must run with a business in scope <em>and</em> inside a Spring transaction (for example
 * {@code tx.execute(...)} after {@link #enter}): only then does the transaction manager set {@code app.business_id},
 * without which row-level security hides every row.
 */
public final class TestBusinesses {

	private TestBusinesses() {
	}

	/** A new active business. The {@code business} table has no row-level security, so plain JDBC is enough. */
	public static long create(JdbcTemplate jdbc) {
		return jdbc.queryForObject("INSERT INTO business (name) VALUES (?) RETURNING id", Long.class,
				"Test business " + UUID.randomUUID().toString().substring(0, 8));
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
