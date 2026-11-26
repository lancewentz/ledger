package com.lance.ledger.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.business.TestBusinesses;

/**
 * A3 (DESIGN.md §5.4, §6.4): row-level security limits the application role to the business set for the current
 * transaction. Each test sets up two businesses, A and B, each with an account and a posted entry, then works as the
 * application does (pooled {@code ledger_app} connection) and checks what it can see and change.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RowLevelSecurityTests {

	private static final String INSUFFICIENT_PRIVILEGE = "42501";

	@Autowired
	DataSource dataSource;

	@Autowired
	JdbcConnectionDetails db;

	long businessA;
	long businessB;
	long accountA;
	long accountB;
	long entryA;
	long entryB;

	@BeforeEach
	void twoBusinessesWithData() throws SQLException {
		businessA = newBusiness();
		businessB = newBusiness();
		long user = queryLong(null, "INSERT INTO app_user (email, password_hash, display_name) "
				+ "VALUES ('rls-' || gen_random_uuid() || '@test.local', 'x', 'Test') RETURNING id");
		accountA = postIn(businessA, user);
		accountB = postIn(businessB, user);
		entryA = queryLong(businessA, "SELECT id FROM journal_entry WHERE business_id = " + businessA);
		entryB = queryLong(businessB, "SELECT id FROM journal_entry WHERE business_id = " + businessB);
	}

	@ParameterizedTest
	@ValueSource(strings = { "account", "journal_entry", "journal_line" })
	void withNoBusinessSetTheApplicationSeesNoRows(String table) throws SQLException {
		var sql = "SELECT count(*) FROM " + table + " WHERE business_id IN (" + businessA + ", " + businessB + ")";

		assertThat(queryLong(null, sql)).isZero();
		// The rows do exist: the owner, which row-level security doesn't apply to, sees them.
		long stored = TestBusinesses.asOwner(db, owner -> owner.queryForObject(sql, Long.class));
		assertThat(stored).isPositive();
	}

	@ParameterizedTest
	@ValueSource(strings = { "account", "journal_entry", "journal_line" })
	void withABusinessSetTheApplicationSeesOnlyThatBusiness(String table) throws SQLException {
		var both = "SELECT count(*) FROM " + table + " WHERE business_id IN (" + businessA + ", " + businessB + ")";
		var onlyA = "SELECT count(*) FROM " + table + " WHERE business_id = " + businessA;
		long storedForA = TestBusinesses.asOwner(db, owner -> owner.queryForObject(onlyA, Long.class));

		assertThat(storedForA).isPositive();
		assertThat(queryLong(businessA, both)).isEqualTo(storedForA);
	}

	@Test
	void anotherBusinessesRowsCannotBeFoundById() throws SQLException {
		assertThat(queryLong(businessA, "SELECT count(*) FROM account WHERE id = " + accountB)).isZero();
		assertThat(queryLong(businessA, "SELECT count(*) FROM journal_entry WHERE id = " + entryB)).isZero();
		assertThat(queryLong(businessA, "SELECT count(*) FROM journal_line WHERE entry_id = " + entryB)).isZero();
		assertThat(queryLong(businessB, "SELECT count(*) FROM account WHERE id = " + accountB)).isOne();
	}

	@Test
	void cannotInsertRowsForAnotherBusiness() {
		var ex = catchThrowableOfType(SQLException.class, () -> inTransaction(businessA, c -> {
			try (var ps = c.prepareStatement(
					"INSERT INTO account (business_id, code, name, type) VALUES (?, 'X1', 'Sneaky', 'ASSET')")) {
				ps.setLong(1, businessB);
				ps.executeUpdate();
			}
		}));

		assertThat(ex.getSQLState()).isEqualTo(INSUFFICIENT_PRIVILEGE);
		assertThat(ex.getMessage()).contains("row-level security");
	}

	@Test
	void cannotInsertAnythingWithNoBusinessSet() {
		var ex = catchThrowableOfType(SQLException.class, () -> inTransaction(null, c -> {
			try (var ps = c.prepareStatement(
					"INSERT INTO account (business_id, code, name, type) VALUES (?, 'X2', 'Orphan', 'ASSET')")) {
				ps.setLong(1, businessA);
				ps.executeUpdate();
			}
		}));

		assertThat(ex.getSQLState()).isEqualTo(INSUFFICIENT_PRIVILEGE);
	}

	@Test
	void cannotMoveARowToAnotherBusiness() {
		var ex = catchThrowableOfType(SQLException.class, () -> inTransaction(businessA, c -> {
			try (var ps = c.prepareStatement("UPDATE account SET business_id = ? WHERE id = ?")) {
				ps.setLong(1, businessB);
				ps.setLong(2, accountA);
				ps.executeUpdate();
			}
		}));

		assertThat(ex.getSQLState()).isEqualTo(INSUFFICIENT_PRIVILEGE);
	}

	@Test
	void updatesDoNotReachAnotherBusinessesRows() throws SQLException {
		int[] updated = new int[1];
		inTransaction(businessA, c -> {
			try (var ps = c.prepareStatement("UPDATE account SET name = 'Renamed by A' WHERE id = ?")) {
				ps.setLong(1, accountB);
				updated[0] = ps.executeUpdate();
			}
		});

		assertThat(updated[0]).isZero();
	}

	@Test
	void theBusinessSettingEndsWithTheTransaction() throws SQLException {
		try (var c = dataSource.getConnection()) {
			c.setAutoCommit(false);
			setBusiness(c, businessA);
			assertThat(count(c, "SELECT count(*) FROM account WHERE id = " + accountA)).isOne();
			c.commit();
			// Same connection, next transaction: nothing is set any more.
			assertThat(count(c, "SELECT count(*) FROM account WHERE id = " + accountA)).isZero();
			c.commit();
		}
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	@FunctionalInterface
	interface SqlWork {

		void run(Connection c) throws SQLException;

	}

	/** Posts a balanced entry in {@code businessId} and returns the id of the account it debits. */
	private long postIn(long businessId, long userId) throws SQLException {
		long[] ids = new long[3];
		inTransaction(businessId, c -> {
			ids[0] = insertAccount(c, businessId, "1000", "ASSET");
			ids[1] = insertAccount(c, businessId, "4000", "REVENUE");
			try (var ps = c.prepareStatement("INSERT INTO journal_entry (business_id, entry_date, description, "
					+ "created_by) VALUES (?, ?, 'RLS test', ?) RETURNING id")) {
				ps.setLong(1, businessId);
				ps.setDate(2, Date.valueOf(LocalDate.of(2026, 11, 20)));
				ps.setLong(3, userId);
				ids[2] = single(ps);
			}
			try (var ps = c.prepareStatement("INSERT INTO journal_line (business_id, entry_id, line_number, "
					+ "account_id, debit, credit) VALUES (?, ?, 1, ?, ?, 0.00), (?, ?, 2, ?, 0.00, ?)")) {
				var amount = new BigDecimal("42.00");
				ps.setLong(1, businessId);
				ps.setLong(2, ids[2]);
				ps.setLong(3, ids[0]);
				ps.setBigDecimal(4, amount);
				ps.setLong(5, businessId);
				ps.setLong(6, ids[2]);
				ps.setLong(7, ids[1]);
				ps.setBigDecimal(8, amount);
				ps.executeUpdate();
			}
		});
		return ids[0];
	}

	private static long insertAccount(Connection c, long businessId, String code, String type) throws SQLException {
		try (var ps = c.prepareStatement(
				"INSERT INTO account (business_id, code, name, type) VALUES (?, ?, 'RLS', ?) RETURNING id")) {
			ps.setLong(1, businessId);
			ps.setString(2, code);
			ps.setString(3, type);
			return single(ps);
		}
	}

	/** Runs the work in a committed transaction on a pooled connection, with {@code businessId} set unless null. */
	private void inTransaction(Long businessId, SqlWork work) throws SQLException {
		try (var c = dataSource.getConnection()) {
			c.setAutoCommit(false);
			if (businessId != null) {
				setBusiness(c, businessId);
			}
			work.run(c);
			c.commit();
		}
	}

	private long queryLong(Long businessId, String sql) throws SQLException {
		long[] result = new long[1];
		inTransaction(businessId, c -> result[0] = count(c, sql));
		return result[0];
	}

	/** A business with its admin (A4 requires one), via the shared test helper. */
	private long newBusiness() {
		return TestBusinesses.create(new JdbcTemplate(dataSource));
	}

	private static void setBusiness(Connection c, long businessId) throws SQLException {
		try (var ps = c.prepareStatement("SELECT set_config('app.business_id', ?, true)")) {
			ps.setString(1, Long.toString(businessId));
			ps.execute();
		}
	}

	private static long count(Connection c, String sql) throws SQLException {
		try (var ps = c.prepareStatement(sql)) {
			return single(ps);
		}
	}

	private static long single(PreparedStatement ps) throws SQLException {
		try (ResultSet rs = ps.executeQuery()) {
			assertThat(rs.next()).as("query returned a row").isTrue();
			return rs.getLong(1);
		}
	}

}
