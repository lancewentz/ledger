package com.lance.ledger.schema;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Arrays;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.context.ActiveProfiles;

import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.business.TestBusinesses;

/**
 * The dev profile adds the V5, V6_1 and V7_1 seeds (DESIGN.md §6.3), and that seed obeys the posting and access rules. Queries run as
 * the database owner, so row-level security doesn't hide the rows being checked.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("dev")
class DevSeedDataTests {

	@Autowired
	Flyway flyway;

	@Autowired
	JdbcConnectionDetails db;

	SingleConnectionDataSource ownerDataSource;
	JdbcTemplate owner;

	@BeforeEach
	void connectAsOwner() {
		ownerDataSource = TestBusinesses.ownerDataSource(db);
		owner = new JdbcTemplate(ownerDataSource);
	}

	@AfterEach
	void disconnect() {
		ownerDataSource.destroy();
	}

	@Test
	void devProfileAppliesSeedMigrations() {
		assertThat(Arrays.stream(flyway.info().applied()).map(MigrationInfo::getVersion).map(Object::toString))
			.containsExactly("1", "2", "3", "4", "5", "6", "6.1", "7", "7.1", "8");
	}

	@Test
	void seedsDemoLoginsWithBcryptHashes() {
		var hashes = owner.queryForList("""
				SELECT password_hash FROM app_user
				 WHERE email IN ('demo@ledger.local', 'admin@ledger.local', 'bookkeeper@ledger.local',
				                 'second@ledger.local') AND status = 'ACTIVE'""", String.class);

		assertThat(hashes).hasSize(4).allSatisfy(hash -> assertThat(hash).startsWith("$2a$10$").hasSize(60));
	}

	@Test
	void seedsRolesAcrossTwoBusinesses() {
		var memberships = owner.queryForList("""
				SELECT u.email || ' ' || b.name || ' ' || m.role
				  FROM business_membership m JOIN app_user u ON u.id = m.user_id JOIN business b ON b.id = m.business_id
				 WHERE m.active ORDER BY 1""", String.class);
		Boolean adminIsSystemAdmin = owner.queryForObject(
				"SELECT system_admin FROM app_user WHERE email = 'admin@ledger.local'", Boolean.class);

		assertThat(memberships).containsExactly(
				"bookkeeper@ledger.local Demo Company USER",
				"demo@ledger.local Demo Company BUSINESS_ADMIN",
				"demo@ledger.local Second Company USER",
				"second@ledger.local Second Company BUSINESS_ADMIN");
		assertThat(adminIsSystemAdmin).isTrue();
	}

	@Test
	void secondCompanyHasItsOwnBalancedBooksNumberedFromOne() {
		Long second = owner.queryForObject("SELECT id FROM business WHERE name = 'Second Company'", Long.class);
		var numbers = owner.queryForList(
				"SELECT entry_number FROM journal_entry WHERE business_id = ? ORDER BY entry_number", Long.class, second);
		BigDecimal cash = owner.queryForObject("""
				SELECT sum(l.debit) - sum(l.credit) FROM journal_line l JOIN account a ON a.id = l.account_id
				 WHERE a.business_id = ? AND a.code = '1000'""", BigDecimal.class, second);

		assertThat(numbers).containsExactly(1L, 2L, 3L);
		assertThat(cash).isEqualByComparingTo("11900.00");
	}

	@Test
	void v5SeedDataBelongsToDemoCompany() {
		Long demo = owner.queryForObject("SELECT id FROM business WHERE name = 'Demo Company'", Long.class);

		assertThat(owner.queryForObject("SELECT count(*) FROM account WHERE business_id = ?", Long.class, demo))
			.isEqualTo(14);
		assertThat(owner.queryForObject("SELECT count(*) FROM journal_entry WHERE business_id = ?", Long.class, demo))
			.isEqualTo(13);
	}

	@Test
	void existingEntryNumbersAreKeptAndTheCounterContinuesAfterThem() {
		var numbers = owner.queryForList("""
				SELECT entry_number FROM journal_entry
				 WHERE business_id = (SELECT id FROM business WHERE name = 'Demo Company') ORDER BY entry_number""",
				Long.class);
		Long next = owner.queryForObject("SELECT next_entry_number FROM business WHERE name = 'Demo Company'",
				Long.class);

		assertThat(numbers).hasSize(13).first().isEqualTo(1L);
		assertThat(numbers).last().isEqualTo(13L);
		assertThat(next).isEqualTo(14L);
	}

	@Test
	void seedsChartOfAccounts() {
		var codes = owner.queryForList("""
				SELECT code FROM account WHERE business_id = (SELECT id FROM business WHERE name = 'Demo Company')
				 ORDER BY code""", String.class);

		assertThat(codes).containsExactly("1000", "1100", "1500", "2000", "2100", "3000", "3100", "3900", "4000", "4100",
				"5000", "5100", "5200", "5300");
	}

	@Test
	void seedEntriesAreBalancedAndIncludeAReversal() {
		Integer entries = owner.queryForObject("SELECT count(*) FROM journal_entry WHERE business_id = "
				+ "(SELECT id FROM business WHERE name = 'Demo Company')", Integer.class);
		Integer unbalanced = owner.queryForObject("""
				SELECT count(*) FROM (
				    SELECT entry_id FROM journal_line GROUP BY entry_id
				    HAVING count(*) < 2 OR sum(debit) <> sum(credit)) bad""", Integer.class);
		Integer reversals = owner.queryForObject(
				"SELECT count(*) FROM journal_entry WHERE reverses_entry_id IS NOT NULL", Integer.class);

		assertThat(entries).isEqualTo(13);
		assertThat(unbalanced).isZero();
		assertThat(reversals).isEqualTo(1);
	}

	@Test
	void cashBalanceMatchesHandCalculation() {
		BigDecimal cash = owner.queryForObject("""
				SELECT sum(l.debit) - sum(l.credit)
				  FROM journal_line l JOIN account a ON a.id = l.account_id
				 WHERE a.code = '1000' AND a.business_id = (SELECT id FROM business WHERE name = 'Demo Company')""",
				BigDecimal.class);

		// 50000 + 20000 - 4000 - 1500 + 3450.75 + 4000 - 5200 - 3000 - 287.40 + 287.40 - 287.40 - 2000
		assertThat(cash).isEqualByComparingTo("61463.35");
	}

}
