package com.lance.ledger.schema;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Arrays;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.lance.ledger.TestcontainersConfiguration;

/** The dev profile adds the V5 seed (DESIGN.md §6.3), and that seed obeys the posting rules. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("dev")
class DevSeedDataTests {

	@Autowired
	Flyway flyway;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void devProfileAppliesSeedMigration() {
		assertThat(Arrays.stream(flyway.info().applied()).map(MigrationInfo::getVersion).map(Object::toString))
			.containsExactly("1", "2", "3", "4", "5");
	}

	@Test
	void seedsDemoUserWithBcryptHash() {
		String hash = jdbc.queryForObject("SELECT password_hash FROM app_user WHERE username = 'demo'", String.class);

		assertThat(hash).startsWith("$2a$10$").hasSize(60);
	}

	@Test
	void seedsChartOfAccounts() {
		var codes = jdbc.queryForList("SELECT code FROM account ORDER BY code", String.class);

		assertThat(codes).containsExactly("1000", "1100", "1500", "2000", "2100", "3000", "3100", "3900", "4000", "4100",
				"5000", "5100", "5200", "5300");
	}

	@Test
	void seedEntriesAreBalancedAndIncludeAReversal() {
		Integer entries = jdbc.queryForObject("SELECT count(*) FROM journal_entry", Integer.class);
		Integer unbalanced = jdbc.queryForObject("""
				SELECT count(*) FROM (
				    SELECT entry_id FROM journal_line GROUP BY entry_id
				    HAVING count(*) < 2 OR sum(debit) <> sum(credit)) bad""", Integer.class);
		Integer reversals = jdbc.queryForObject("SELECT count(*) FROM journal_entry WHERE reverses_entry_id IS NOT NULL",
				Integer.class);

		assertThat(entries).isEqualTo(13);
		assertThat(unbalanced).isZero();
		assertThat(reversals).isEqualTo(1);
	}

	@Test
	void cashBalanceMatchesHandCalculation() {
		BigDecimal cash = jdbc.queryForObject("""
				SELECT sum(l.debit) - sum(l.credit)
				  FROM journal_line l JOIN account a ON a.id = l.account_id
				 WHERE a.code = '1000'""", BigDecimal.class);

		// 50000 + 20000 - 4000 - 1500 + 3450.75 + 4000 - 5200 - 3000 - 287.40 + 287.40 - 287.40 - 2000
		assertThat(cash).isEqualByComparingTo("61463.35");
	}

}
