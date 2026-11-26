package com.lance.ledger.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.business.TestBusinesses;

/**
 * Proves the database itself rejects journal data that breaks the posting rules (DESIGN.md §5.2, §6.2, §6.4), using raw
 * SQL with explicit commits so the deferred constraint triggers actually run.
 * <p>
 * Most statements run as the application does: a pooled connection (role {@code ledger_app}) with
 * {@code app.business_id} set for the transaction. Rules that the application role can't even attempt (it has no
 * DELETE privilege) are also checked as the database owner, to show the triggers and foreign keys hold regardless.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class JournalIntegrityTests {

	private static final String CHECK_VIOLATION = "23514";
	private static final String INTEGRITY_CONSTRAINT_VIOLATION = "23000";
	private static final String FOREIGN_KEY_VIOLATION = "23503";
	private static final String UNIQUE_VIOLATION = "23505";
	private static final String INSUFFICIENT_PRIVILEGE = "42501";

	@Autowired
	DataSource dataSource;

	@Autowired
	JdbcConnectionDetails db;

	long business;
	long userId;
	long cashId;
	long revenueId;

	@BeforeEach
	void createBusinessUserAndAccounts() throws SQLException {
		var suffix = UUID.randomUUID().toString().substring(0, 8);
		business = newBusiness();
		inCommittedTransaction(c -> {
			userId = insertReturningId(c, "INSERT INTO app_user (email, password_hash, display_name) "
					+ "VALUES (?, 'x', 'Test')", "integrity-" + suffix + "@test.local");
			cashId = insertAccount(c, business, "1000", "ASSET", null);
			revenueId = insertAccount(c, business, "4000", "REVENUE", null);
		});
	}

	@Test
	void balancedEntryCommitsWithHeaderInsertedBeforeLines() throws SQLException {
		long entryId = postBalancedEntry();

		inCommittedTransaction(c -> {
			try (var ps = c.prepareStatement(
					"SELECT count(*), sum(debit), sum(credit) FROM journal_line WHERE entry_id = ?")) {
				ps.setLong(1, entryId);
				try (ResultSet rs = ps.executeQuery()) {
					rs.next();
					assertThat(rs.getInt(1)).isEqualTo(2);
					assertThat(rs.getBigDecimal(2)).isEqualByComparingTo("100.00");
					assertThat(rs.getBigDecimal(3)).isEqualByComparingTo("100.00");
				}
			}
		});
	}

	@Test
	void unbalancedEntryIsRejectedAtCommit() {
		var ex = commitAndExpectFailure(c -> {
			long entryId = insertEntry(c, null);
			insertLine(c, entryId, 1, cashId, "1500.00", "0.00");
			insertLine(c, entryId, 2, revenueId, "0.00", "1400.00");
		});

		assertThat(ex.getSQLState()).isEqualTo(CHECK_VIOLATION);
		assertThat(ex.getMessage()).contains("not balanced", "1500.00", "1400.00");
	}

	@Test
	void oneLineEntryIsRejectedAtCommit() {
		var ex = commitAndExpectFailure(c -> {
			long entryId = insertEntry(c, null);
			insertLine(c, entryId, 1, cashId, "100.00", "0.00");
		});

		assertThat(ex.getSQLState()).isEqualTo(CHECK_VIOLATION);
		assertThat(ex.getMessage()).contains("at least 2");
	}

	@Test
	void entryWithNoLinesIsRejectedAtCommit() {
		var ex = commitAndExpectFailure(c -> insertEntry(c, null));

		assertThat(ex.getSQLState()).isEqualTo(CHECK_VIOLATION);
		assertThat(ex.getMessage()).contains("at least 2");
	}

	@Test
	void unbalancedLinesAddedToAnExistingEntryAreRejected() throws SQLException {
		long entryId = postBalancedEntry();

		var ex = commitAndExpectFailure(c -> insertLine(c, entryId, 3, cashId, "50.00", "0.00"));

		assertThat(ex.getSQLState()).isEqualTo(CHECK_VIOLATION);
		assertThat(ex.getMessage()).contains("not balanced");
	}

	/** R2 (exactly one side is positive) and R3 (amounts are non-negative). */
	@ParameterizedTest(name = "debit {0}, credit {1}")
	@CsvSource({ "100.00, 100.00", "0.00, 0.00", "-100.00, 0.00", "0.00, -100.00" })
	void lineMustHaveExactlyOnePositiveSide(String debit, String credit) {
		var ex = commitAndExpectFailure(c -> {
			long entryId = insertEntry(c, null);
			insertLine(c, entryId, 1, cashId, debit, credit);
		});

		assertThat(ex.getSQLState()).isEqualTo(CHECK_VIOLATION);
	}

	/** R3: amounts are stored with exactly 2 decimals and at most 19 digits; nothing is silently rounded. */
	@ParameterizedTest(name = "debit {0}")
	@ValueSource(strings = { "10.005", "1.500", "1.5", "100", "100000000000000000.00" })
	void amountMustHaveExactlyTwoDecimalsAndFitNineteenDigits(String debit) {
		var ex = commitAndExpectFailure(c -> {
			long entryId = insertEntry(c, null);
			insertLine(c, entryId, 1, cashId, debit, "0.00");
		});

		assertThat(ex.getSQLState()).isEqualTo(CHECK_VIOLATION);
	}

	@Test
	void largestAllowedAmountIsAccepted() throws SQLException {
		inCommittedTransaction(c -> {
			long entryId = insertEntry(c, null);
			insertLine(c, entryId, 1, cashId, "99999999999999999.99", "0.00");
			insertLine(c, entryId, 2, revenueId, "0.00", "99999999999999999.99");
		});
	}

	/** R5: posted entries and lines cannot be changed, even by a no-op update. */
	@ParameterizedTest
	@ValueSource(strings = {
			"UPDATE journal_entry SET description = 'changed' WHERE id = ?",
			"UPDATE journal_line SET debit = debit WHERE entry_id = ?" })
	void postedEntriesCannotBeUpdated(String sql) throws SQLException {
		long entryId = postBalancedEntry();

		var ex = commitAndExpectFailure(c -> executeUpdate(c, sql, entryId));

		assertThat(ex.getSQLState()).isEqualTo(INTEGRITY_CONSTRAINT_VIOLATION);
		assertThat(ex.getMessage()).contains("immutable");
	}

	/** R5 holds even for the database owner, who bypasses row-level security and has every privilege. */
	@ParameterizedTest
	@ValueSource(strings = {
			"UPDATE journal_entry SET description = 'changed' WHERE id = ?",
			"DELETE FROM journal_entry WHERE id = ?",
			"UPDATE journal_line SET debit = debit WHERE entry_id = ?",
			"DELETE FROM journal_line WHERE entry_id = ?" })
	void postedEntriesAreImmutableEvenForTheOwner(String sql) throws SQLException {
		long entryId = postBalancedEntry();

		var ex = catchThrowableOfType(SQLException.class, () -> asOwner(c -> executeUpdate(c, sql, entryId)));

		assertThat(ex.getSQLState()).isEqualTo(INTEGRITY_CONSTRAINT_VIOLATION);
		assertThat(ex.getMessage()).contains("immutable");
	}

	/** The application role has no DELETE privilege on any table. */
	@ParameterizedTest
	@ValueSource(strings = {
			"DELETE FROM journal_entry WHERE id = ?",
			"DELETE FROM journal_line WHERE entry_id = ?",
			"DELETE FROM account WHERE id = ?",
			"DELETE FROM business WHERE id = ?",
			"DELETE FROM app_user WHERE id = ?",
			"DELETE FROM business_membership WHERE id = ?" })
	void applicationRoleCannotDelete(String sql) throws SQLException {
		long entryId = postBalancedEntry();

		var ex = commitAndExpectFailure(c -> executeUpdate(c, sql, entryId));

		assertThat(ex.getSQLState()).isEqualTo(INSUFFICIENT_PRIVILEGE);
	}

	/** R7: the foreign key keeps an account with postings from being deleted, even by the owner. */
	@Test
	void accountWithPostedLinesCannotBeDeleted() throws SQLException {
		postBalancedEntry();

		var ex = catchThrowableOfType(SQLException.class,
				() -> asOwner(c -> executeUpdate(c, "DELETE FROM account WHERE id = ?", cashId)));

		assertThat(ex.getSQLState()).isEqualTo(FOREIGN_KEY_VIOLATION);
	}

	/** R8: an entry can be reversed only once. */
	@Test
	void entryCanBeReversedOnlyOnce() throws SQLException {
		long originalId = postBalancedEntry();
		inCommittedTransaction(c -> insertReversal(c, originalId));

		var ex = commitAndExpectFailure(c -> insertReversal(c, originalId));

		assertThat(ex.getSQLState()).isEqualTo(UNIQUE_VIOLATION);
	}

	/** R9: numbers count from 1 per business, and a rolled-back entry gives its number back, so there are no gaps. */
	@Test
	void entryNumbersArePerBusinessAndHaveNoGaps() throws SQLException {
		long first = entryNumber(postBalancedEntry());
		long rolledBack;
		try (var c = appConnection(business)) {
			rolledBack = entryNumber(c, insertEntry(c, null));
			c.rollback();
		}
		long next = entryNumber(postBalancedEntry());

		assertThat(first).isEqualTo(1);
		assertThat(rolledBack).isEqualTo(2);
		assertThat(next).isEqualTo(2);
	}

	/** R9: the database assigns the number; a value supplied by the caller is ignored. */
	@Test
	void suppliedEntryNumberIsIgnored() throws SQLException {
		postBalancedEntry();
		long[] id = new long[1];
		inCommittedTransaction(c -> {
			try (var ps = c.prepareStatement("""
					INSERT INTO journal_entry (business_id, entry_number, entry_date, description, created_by)
					VALUES (?, 999, ?, 'Chosen number', ?) RETURNING id""")) {
				ps.setLong(1, business);
				ps.setDate(2, Date.valueOf(LocalDate.of(2026, 11, 20)));
				ps.setLong(3, userId);
				id[0] = singleLong(ps);
			}
			insertLine(c, id[0], 1, cashId, "1.00", "0.00");
			insertLine(c, id[0], 2, revenueId, "0.00", "1.00");
		});

		assertThat(entryNumber(id[0])).isEqualTo(2);
	}

	// --- R10: everything in an entry belongs to one business -------------------------------------------------------

	@Test
	void lineCannotPostToAnotherBusinessesAccount() throws SQLException {
		long otherBusiness = newBusiness();
		long[] otherCash = new long[1];
		inCommittedTransaction(otherBusiness, c -> otherCash[0] = insertAccount(c, otherBusiness, "1000", "ASSET", null));

		var ex = commitAndExpectFailure(c -> {
			long entryId = insertEntry(c, null);
			insertLine(c, entryId, 1, otherCash[0], "10.00", "0.00");
			insertLine(c, entryId, 2, revenueId, "0.00", "10.00");
		});

		assertThat(ex.getSQLState()).isEqualTo(FOREIGN_KEY_VIOLATION);
	}

	@Test
	void accountParentMustBeInTheSameBusiness() throws SQLException {
		long otherBusiness = newBusiness();
		long[] otherParent = new long[1];
		inCommittedTransaction(otherBusiness,
				c -> otherParent[0] = insertAccount(c, otherBusiness, "1000", "ASSET", null));

		var ex = commitAndExpectFailure(c -> insertAccount(c, business, "1010", "ASSET", otherParent[0]));

		assertThat(ex.getSQLState()).isEqualTo(FOREIGN_KEY_VIOLATION);
	}

	@Test
	void reversalMustBeInTheSameBusinessAsItsOriginal() throws SQLException {
		long otherBusiness = newBusiness();
		long[] other = new long[3];
		inCommittedTransaction(otherBusiness, c -> {
			other[0] = insertAccount(c, otherBusiness, "1000", "ASSET", null);
			other[1] = insertAccount(c, otherBusiness, "4000", "REVENUE", null);
			other[2] = insertEntry(c, otherBusiness, null);
			insertLine(c, otherBusiness, other[2], 1, other[0], "5.00", "0.00");
			insertLine(c, otherBusiness, other[2], 2, other[1], "0.00", "5.00");
		});

		var ex = commitAndExpectFailure(c -> insertReversal(c, other[2]));

		assertThat(ex.getSQLState()).isEqualTo(FOREIGN_KEY_VIOLATION);
	}

	/** Setup already created code 1000 in this test's business: another business may reuse it, this one may not. */
	@Test
	void accountCodesAreUniquePerBusiness() throws SQLException {
		long otherBusiness = newBusiness();

		inCommittedTransaction(otherBusiness, c -> insertAccount(c, otherBusiness, "1000", "ASSET", null));
		var ex = commitAndExpectFailure(c -> insertAccount(c, business, "1000", "ASSET", null));

		assertThat(ex.getSQLState()).isEqualTo(UNIQUE_VIOLATION);
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	@FunctionalInterface
	interface SqlWork {

		void run(Connection c) throws SQLException;

	}

	/** A pooled (ledger_app) connection in a transaction scoped to {@code businessId}, as the application uses. */
	private Connection appConnection(long businessId) throws SQLException {
		var c = dataSource.getConnection();
		c.setAutoCommit(false);
		try (var ps = c.prepareStatement("SELECT set_config('app.business_id', ?, true)")) {
			ps.setString(1, Long.toString(businessId));
			ps.execute();
		}
		return c;
	}

	private void inCommittedTransaction(SqlWork work) throws SQLException {
		inCommittedTransaction(business, work);
	}

	private void inCommittedTransaction(long businessId, SqlWork work) throws SQLException {
		try (var c = appConnection(businessId)) {
			work.run(c);
			c.commit();
		}
	}

	/** Runs the work as the database owner on a separate, unpooled connection, and commits. */
	private void asOwner(SqlWork work) throws SQLException {
		try (var c = DriverManager.getConnection(db.getJdbcUrl(), db.getUsername(), db.getPassword())) {
			c.setAutoCommit(false);
			work.run(c);
			c.commit();
		}
	}

	/** Runs the work and commits; returns the error raised by either step (deferred triggers raise at commit). */
	private SQLException commitAndExpectFailure(SqlWork work) {
		return catchThrowableOfType(SQLException.class, () -> inCommittedTransaction(work));
	}

	/** A business with its admin (A4 requires one), via the shared test helper. */
	private long newBusiness() {
		return TestBusinesses.create(new JdbcTemplate(dataSource));
	}

	private long postBalancedEntry() throws SQLException {
		long[] id = new long[1];
		inCommittedTransaction(c -> {
			id[0] = insertEntry(c, null);
			insertLine(c, id[0], 1, cashId, "100.00", "0.00");
			insertLine(c, id[0], 2, revenueId, "0.00", "100.00");
		});
		return id[0];
	}

	private void insertReversal(Connection c, long originalId) throws SQLException {
		long entryId = insertEntry(c, originalId);
		insertLine(c, entryId, 1, cashId, "0.00", "100.00");
		insertLine(c, entryId, 2, revenueId, "100.00", "0.00");
	}

	private long insertAccount(Connection c, long businessId, String code, String type, Long parentId)
			throws SQLException {
		try (var ps = c.prepareStatement("""
				INSERT INTO account (business_id, code, name, type, parent_id)
				VALUES (?, ?, 'Test account', ?, ?) RETURNING id""")) {
			ps.setLong(1, businessId);
			ps.setString(2, code);
			ps.setString(3, type);
			ps.setObject(4, parentId);
			return singleLong(ps);
		}
	}

	private long insertEntry(Connection c, Long reversesEntryId) throws SQLException {
		return insertEntry(c, business, reversesEntryId);
	}

	private long insertEntry(Connection c, long businessId, Long reversesEntryId) throws SQLException {
		try (var ps = c.prepareStatement("""
				INSERT INTO journal_entry (business_id, entry_date, description, reverses_entry_id, created_by)
				VALUES (?, ?, 'Test entry', ?, ?) RETURNING id""")) {
			ps.setLong(1, businessId);
			ps.setDate(2, Date.valueOf(LocalDate.of(2026, 11, 20)));
			ps.setObject(3, reversesEntryId);
			ps.setLong(4, userId);
			return singleLong(ps);
		}
	}

	private void insertLine(Connection c, long entryId, int lineNumber, long accountId, String debit, String credit)
			throws SQLException {
		insertLine(c, business, entryId, lineNumber, accountId, debit, credit);
	}

	private void insertLine(Connection c, long businessId, long entryId, int lineNumber, long accountId, String debit,
			String credit) throws SQLException {
		try (var ps = c.prepareStatement("""
				INSERT INTO journal_line (business_id, entry_id, line_number, account_id, debit, credit)
				VALUES (?, ?, ?, ?, ?, ?)""")) {
			ps.setLong(1, businessId);
			ps.setLong(2, entryId);
			ps.setShort(3, (short) lineNumber);
			ps.setLong(4, accountId);
			ps.setBigDecimal(5, new BigDecimal(debit));
			ps.setBigDecimal(6, new BigDecimal(credit));
			ps.executeUpdate();
		}
	}

	private static void executeUpdate(Connection c, String sql, long id) throws SQLException {
		try (var ps = c.prepareStatement(sql)) {
			ps.setLong(1, id);
			ps.executeUpdate();
		}
	}

	private long entryNumber(long entryId) throws SQLException {
		long[] number = new long[1];
		inCommittedTransaction(c -> number[0] = entryNumber(c, entryId));
		return number[0];
	}

	private static long entryNumber(Connection c, long entryId) throws SQLException {
		try (var ps = c.prepareStatement("SELECT entry_number FROM journal_entry WHERE id = ?")) {
			ps.setLong(1, entryId);
			return singleLong(ps);
		}
	}

	private static long insertReturningId(Connection c, String insertSql, String param) throws SQLException {
		try (var ps = c.prepareStatement(insertSql + " RETURNING id")) {
			ps.setString(1, param);
			return singleLong(ps);
		}
	}

	private static long singleLong(PreparedStatement ps) throws SQLException {
		try (ResultSet rs = ps.executeQuery()) {
			assertThat(rs.next()).as("query returned a row").isTrue();
			return rs.getLong(1);
		}
	}

}
