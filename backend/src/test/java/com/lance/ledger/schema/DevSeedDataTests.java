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
 * The dev profile adds the V5, V6_1, V7_1 and V9_1 seeds (DESIGN.md §6.3, §6.5), and that seed obeys the posting and access rules. Queries run as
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
			.containsExactly("1", "2", "3", "4", "5", "6", "6.1", "7", "7.1", "8", "9", "9.1", "9.2", "10", "10.1", "11", "12");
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

		assertThat(numbers).containsExactly(1L, 2L, 3L, 4L);
		// 10000 + 2500 - 600 + 1800 (V9_1, last fiscal year)
		assertThat(cash).isEqualByComparingTo("13700.00");
	}

	@Test
	void v5SeedDataBelongsToDemoCompany() {
		Long demo = owner.queryForObject("SELECT id FROM business WHERE name = 'Demo Company'", Long.class);

		assertThat(owner.queryForObject("SELECT count(*) FROM account WHERE business_id = ?", Long.class, demo))
			.isEqualTo(14);
		assertThat(owner.queryForObject(
				"SELECT count(*) FROM journal_entry WHERE business_id = ? AND entry_date >= DATE '2026-01-01'",
				Long.class, demo)).isEqualTo(13);
	}

	@Test
	void existingEntryNumbersAreKeptAndTheCounterContinuesAfterThem() {
		var numbers = owner.queryForList("""
				SELECT entry_number FROM journal_entry
				 WHERE business_id = (SELECT id FROM business WHERE name = 'Demo Company') ORDER BY entry_number""",
				Long.class);
		Long next = owner.queryForObject("SELECT next_entry_number FROM business WHERE name = 'Demo Company'",
				Long.class);

		// 15 from V5 and V9_1, 25 from V9_2
		assertThat(numbers).hasSize(40).first().isEqualTo(1L);
		assertThat(numbers).last().isEqualTo(40L);
		assertThat(next).isEqualTo(41L);
	}

	@Test
	void demoCompanyHasSeveralPastFiscalYears() {
		var perYear = owner.queryForList("""
				SELECT y || ' ' || count(*)
				  FROM (SELECT extract(year FROM entry_date)::int AS y FROM journal_entry
				         WHERE business_id = (SELECT id FROM business WHERE name = 'Demo Company')) e
				 GROUP BY y ORDER BY y""", String.class);

		// V9_2's history, V9_1's two FY2025 entries, and V5's FY2026 entries
		assertThat(perYear).containsExactly("2023 9", "2024 9", "2025 9", "2026 13");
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

		assertThat(entries).isEqualTo(40);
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

		// 50000 + 20000 - 4000 - 1500 + 3450.75 + 4000 - 5200 - 3000 - 287.40 + 287.40 - 287.40 - 2000, plus V9_1's
		// 8000 - 1500 in FY2025, plus V9_2's history: FY2023 +11460.25, FY2024 -274.20, FY2025 -1718.10
		assertThat(cash).isEqualByComparingTo("77431.30");
	}

	@Test
	void seedsYearEndSettings() {
		var settings = owner.queryForList("""
				SELECT b.name || ' ' || b.fiscal_year_end_month || ' ' || a.code || ' '
				       || COALESCE(b.locked_through::text, '-') || ' ' || COALESCE(u.email, '-')
				  FROM business b
				  JOIN account a ON a.id = b.retained_earnings_account_id
				  LEFT JOIN app_user u ON u.id = b.locked_through_changed_by
				 WHERE b.name IN ('Demo Company', 'Second Company') ORDER BY b.name""", String.class);

		assertThat(settings).containsExactly("Demo Company 12 3900 - -",
				"Second Company 6 3900 2026-06-30 second@ledger.local");
	}

	@Test
	void seedsPriorFiscalYearIncome() {
		// Revenue minus expense before each business's current fiscal year: FY2026 from 2026-01-01, and FY2027 from
		// 2026-07-01 for Second Company's June year end. Demo Company: FY2023 6060.25 + FY2024 1525.80 + FY2025 6781.90.
		assertThat(priorIncome("Demo Company", "2026-01-01")).isEqualByComparingTo("14367.95");
		assertThat(priorIncome("Demo Company", "2024-01-01")).isEqualByComparingTo("6060.25");
		assertThat(priorIncome("Second Company", "2026-07-01")).isEqualByComparingTo("1800.00");
	}

	@Test
	void seedsAccountSubtypes() {
		var marked = owner.queryForList("""
				SELECT b.name || ' ' || a.code || ' ' || a.subtype
				  FROM account a JOIN business b ON b.id = a.business_id
				 WHERE a.subtype IS NOT NULL AND b.name IN ('Demo Company', 'Second Company')
				 ORDER BY b.name, a.code""", String.class);

		assertThat(marked).containsExactly("Demo Company 1000 CASH", "Demo Company 3100 DRAWS",
				"Second Company 1000 CASH");
	}

	@Test
	void seedsDrawsInEarlierFiscalYears() {
		// Owner draws before FY2026 (V9_2: 1500 + 2500 + 2000) close into Retained Earnings: 14367.95 - 6000.00.
		BigDecimal draws = owner.queryForObject("""
				SELECT sum(l.debit) - sum(l.credit)
				  FROM journal_line l
				  JOIN journal_entry e ON e.id = l.entry_id
				  JOIN account a ON a.id = l.account_id
				 WHERE a.subtype = 'DRAWS' AND e.entry_date < DATE '2026-01-01'
				   AND a.business_id = (SELECT id FROM business WHERE name = 'Demo Company')""", BigDecimal.class);
		assertThat(draws).isEqualByComparingTo("6000.00");
	}

	private BigDecimal priorIncome(String business, String fiscalYearStart) {
		return owner.queryForObject("""
				SELECT sum(l.credit) - sum(l.debit)
				  FROM journal_line l
				  JOIN journal_entry e ON e.id = l.entry_id
				  JOIN account a ON a.id = l.account_id
				 WHERE a.type IN ('REVENUE', 'EXPENSE') AND e.entry_date < ?::date
				   AND a.business_id = (SELECT id FROM business WHERE name = ?)""", BigDecimal.class, fiscalYearStart,
				business);
	}

}
