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
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import com.lance.ledger.TestcontainersConfiguration;

/**
 * Proves the database itself rejects journal data that breaks the posting rules (DESIGN.md §5.2, §6.2), using raw
 * SQL with explicit commits so the deferred constraint triggers actually run. Committed rows stay in the shared test
 * database (they are immutable by design), so each test creates its own uniquely named user and accounts.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class JournalIntegrityTests {

	private static final String CHECK_VIOLATION = "23514";
	private static final String INTEGRITY_CONSTRAINT_VIOLATION = "23000";
	private static final String FOREIGN_KEY_VIOLATION = "23503";
	private static final String UNIQUE_VIOLATION = "23505";

	@Autowired
	DataSource dataSource;

	long userId;
	long cashId;
	long revenueId;

	@BeforeEach
	void createUserAndAccounts() throws SQLException {
		var suffix = UUID.randomUUID().toString().substring(0, 8);
		inCommittedTransaction(c -> {
			userId = insertReturningId(c, "INSERT INTO app_user (username, password_hash, display_name) VALUES (?, 'x', 'Test')",
					"user-" + suffix);
			cashId = insertReturningId(c, "INSERT INTO account (code, name, type) VALUES (?, 'Cash', 'ASSET')", "C-" + suffix);
			revenueId = insertReturningId(c, "INSERT INTO account (code, name, type) VALUES (?, 'Revenue', 'REVENUE')",
					"R-" + suffix);
		});
	}

	@Test
	void balancedEntryCommitsWithHeaderInsertedBeforeLines() throws SQLException {
		long entryId = postBalancedEntry();

		try (var c = dataSource.getConnection();
				var ps = c.prepareStatement("SELECT count(*), sum(debit), sum(credit) FROM journal_line WHERE entry_id = ?")) {
			ps.setLong(1, entryId);
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				assertThat(rs.getInt(1)).isEqualTo(2);
				assertThat(rs.getBigDecimal(2)).isEqualByComparingTo("100.00");
				assertThat(rs.getBigDecimal(3)).isEqualByComparingTo("100.00");
			}
		}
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

	/** R5: posted entries and lines cannot be changed or removed, even by a no-op update. */
	@ParameterizedTest
	@ValueSource(strings = {
			"UPDATE journal_entry SET description = 'changed' WHERE id = ?",
			"DELETE FROM journal_entry WHERE id = ?",
			"UPDATE journal_line SET debit = debit WHERE entry_id = ?",
			"DELETE FROM journal_line WHERE entry_id = ?" })
	void postedEntriesAreImmutable(String sql) throws SQLException {
		long entryId = postBalancedEntry();

		var ex = commitAndExpectFailure(c -> {
			try (var ps = c.prepareStatement(sql)) {
				ps.setLong(1, entryId);
				ps.executeUpdate();
			}
		});

		assertThat(ex.getSQLState()).isEqualTo(INTEGRITY_CONSTRAINT_VIOLATION);
		assertThat(ex.getMessage()).contains("immutable");
	}

	/** R7: the foreign key keeps an account with postings from being deleted. */
	@Test
	void accountWithPostedLinesCannotBeDeleted() throws SQLException {
		postBalancedEntry();

		var ex = commitAndExpectFailure(c -> {
			try (var ps = c.prepareStatement("DELETE FROM account WHERE id = ?")) {
				ps.setLong(1, cashId);
				ps.executeUpdate();
			}
		});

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

	/** R9: numbers come from a sequence, so a rolled-back entry's number is skipped, never reused. */
	@Test
	void entryNumbersIncreaseAndAreNeverReused() throws SQLException {
		long first = entryNumber(postBalancedEntry());
		long rolledBack;
		try (var c = dataSource.getConnection()) {
			c.setAutoCommit(false);
			rolledBack = entryNumber(c, insertEntry(c, null));
			c.rollback();
		}
		long next = entryNumber(postBalancedEntry());

		assertThat(rolledBack).isGreaterThan(first);
		assertThat(next).isGreaterThan(rolledBack);
	}

	// --- helpers ---------------------------------------------------------------------------------------------------

	@FunctionalInterface
	interface SqlWork {

		void run(Connection c) throws SQLException;

	}

	private void inCommittedTransaction(SqlWork work) throws SQLException {
		try (var c = dataSource.getConnection()) {
			c.setAutoCommit(false);
			work.run(c);
			c.commit();
		}
	}

	/** Runs the work and commits; returns the error raised by either step (deferred triggers raise at commit). */
	private SQLException commitAndExpectFailure(SqlWork work) {
		return catchThrowableOfType(SQLException.class, () -> inCommittedTransaction(work));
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

	private long insertEntry(Connection c, Long reversesEntryId) throws SQLException {
		try (var ps = c.prepareStatement("""
				INSERT INTO journal_entry (entry_date, description, reverses_entry_id, created_by)
				VALUES (?, 'Test entry', ?, ?) RETURNING id""")) {
			ps.setDate(1, Date.valueOf(LocalDate.of(2026, 11, 20)));
			ps.setObject(2, reversesEntryId);
			ps.setLong(3, userId);
			return singleLong(ps);
		}
	}

	private void insertLine(Connection c, long entryId, int lineNumber, long accountId, String debit, String credit)
			throws SQLException {
		try (var ps = c.prepareStatement("""
				INSERT INTO journal_line (entry_id, line_number, account_id, debit, credit)
				VALUES (?, ?, ?, ?, ?)""")) {
			ps.setLong(1, entryId);
			ps.setShort(2, (short) lineNumber);
			ps.setLong(3, accountId);
			ps.setBigDecimal(4, new BigDecimal(debit));
			ps.setBigDecimal(5, new BigDecimal(credit));
			ps.executeUpdate();
		}
	}

	private long entryNumber(long entryId) throws SQLException {
		try (var c = dataSource.getConnection()) {
			return entryNumber(c, entryId);
		}
	}

	private long entryNumber(Connection c, long entryId) throws SQLException {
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
			rs.next();
			return rs.getLong(1);
		}
	}

}
