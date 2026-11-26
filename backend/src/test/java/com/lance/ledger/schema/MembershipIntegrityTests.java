package com.lance.ledger.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.auth.TestAuth;
import com.lance.ledger.business.MembershipRole;
import com.lance.ledger.business.TestBusinesses;

/**
 * The V7 database backstops for the access rules (DESIGN.md §5.4), with raw SQL as the application role and explicit
 * commits so the deferred triggers run: A4 every business keeps a business admin, A5 a system admin remains, A6 system
 * admins have no memberships. The service layer checks the same rules first (see the API tests).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class MembershipIntegrityTests {

	private static final String CHECK_VIOLATION = "23514";

	@Autowired
	DataSource dataSource;

	@Autowired
	JdbcTemplate jdbc;

	long business;
	long admin;

	@BeforeEach
	void businessWithOneAdmin() {
		business = TestBusinesses.create(jdbc);
		admin = TestBusinesses.adminOf(jdbc, business);
	}

	// --- A4 ----------------------------------------------------------------------------------------------------------

	@Test
	void businessWithoutAnAdminIsRejectedAtCommit() {
		var ex = commitAndExpectFailure(c -> execute(c, "INSERT INTO business (name) VALUES ('No admin')"));

		assertThat(ex.getSQLState()).isEqualTo(CHECK_VIOLATION);
		assertThat(ex.getMessage()).contains("would have no business admin");
	}

	@Test
	void lastAdminCannotBeDemoted() {
		var ex = commitAndExpectFailure(c -> execute(c, "UPDATE business_membership SET role = 'USER' "
				+ "WHERE business_id = " + business + " AND user_id = " + admin));

		assertThat(ex.getSQLState()).isEqualTo(CHECK_VIOLATION);
	}

	@Test
	void lastAdminMembershipCannotBeDeactivated() {
		var ex = commitAndExpectFailure(c -> execute(c, "UPDATE business_membership SET active = FALSE "
				+ "WHERE business_id = " + business + " AND user_id = " + admin));

		assertThat(ex.getSQLState()).isEqualTo(CHECK_VIOLATION);
	}

	@Test
	void lastAdminsUserCannotBeDeactivated() {
		var ex = commitAndExpectFailure(
				c -> execute(c, "UPDATE app_user SET status = 'DEACTIVATED' WHERE id = " + admin));

		assertThat(ex.getSQLState()).isEqualTo(CHECK_VIOLATION);
		assertThat(ex.getMessage()).contains("Business " + business);
	}

	@Test
	void anInvitedAdminCountsSoTheOtherMayStepDown() throws SQLException {
		long invited = jdbc.queryForObject("INSERT INTO app_user (email, display_name, status) "
				+ "VALUES (?, 'Invited', 'INVITED') RETURNING id", Long.class, TestAuth.uniqueEmail("invited"));
		TestBusinesses.addMember(jdbc, business, invited, MembershipRole.BUSINESS_ADMIN);

		inCommittedTransaction(c -> execute(c, "UPDATE business_membership SET active = FALSE "
				+ "WHERE business_id = " + business + " AND user_id = " + admin));
	}

	// --- A5 ----------------------------------------------------------------------------------------------------------

	/**
	 * System admins are shared by the whole test database, so this deactivates all of them in one statement and checks
	 * the trigger immediately; the transaction then rolls back, leaving everything as it was.
	 */
	@Test
	void theLastSystemAdminCannotBeDeactivated() throws SQLException {
		TestAuth.createUser(jdbc, "a5", true);
		try (var c = dataSource.getConnection()) {
			c.setAutoCommit(false);
			try {
				var ex = catchThrowableOfType(SQLException.class, () -> {
					execute(c, "SET CONSTRAINTS system_has_admin IMMEDIATE");
					execute(c, "UPDATE app_user SET status = 'DEACTIVATED' WHERE system_admin");
				});
				assertThat(ex.getSQLState()).isEqualTo(CHECK_VIOLATION);
				assertThat(ex.getMessage()).contains("last system admin");
			}
			finally {
				c.rollback();
			}
		}
	}

	// --- A6 ----------------------------------------------------------------------------------------------------------

	@Test
	void systemAdminCannotBecomeAMember() {
		long sysadmin = TestAuth.createUser(jdbc, "a6", true);

		var ex = commitAndExpectFailure(c -> execute(c, "INSERT INTO business_membership (business_id, user_id, role) "
				+ "VALUES (" + business + ", " + sysadmin + ", 'USER')"));

		assertThat(ex.getSQLState()).isEqualTo(CHECK_VIOLATION);
		assertThat(ex.getMessage()).contains("is a system admin");
	}

	@Test
	void memberCannotBecomeASystemAdmin() {
		var ex = commitAndExpectFailure(c -> execute(c, "UPDATE app_user SET system_admin = TRUE WHERE id = " + admin));

		assertThat(ex.getSQLState()).isEqualTo(CHECK_VIOLATION);
		assertThat(ex.getMessage()).contains("has business memberships");
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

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

	private SQLException commitAndExpectFailure(SqlWork work) {
		return catchThrowableOfType(SQLException.class, () -> inCommittedTransaction(work));
	}

	private static void execute(Connection c, String sql) throws SQLException {
		try (var statement = c.createStatement()) {
			statement.execute(sql);
		}
	}

}
