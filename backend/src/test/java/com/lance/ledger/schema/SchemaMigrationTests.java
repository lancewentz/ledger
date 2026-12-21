package com.lance.ledger.schema;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.lance.ledger.TestcontainersConfiguration;

/** Without the dev profile, a fresh database gets the schema migrations only, never the seed data. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class SchemaMigrationTests {

	@Autowired
	Flyway flyway;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void schemaMigrationsApplyCleanlyWithoutSeedData() {
		var info = flyway.info();

		assertThat(info.pending()).isEmpty();
		assertThat(Arrays.stream(info.applied()).map(MigrationInfo::getVersion).map(Object::toString))
			.containsExactly("1", "2", "3", "4", "6", "7", "8", "9", "10", "11", "12");
	}

	@Test
	void applicationConnectionsRunAsTheRestrictedRole() {
		assertThat(jdbc.queryForObject("SELECT current_user", String.class)).isEqualTo("ledger_app");
	}

	@Test
	void migrationsRanAsTheOwnerNotAsTheApplicationRole() {
		var installedBy = Arrays.stream(flyway.info().applied()).map(MigrationInfo::getInstalledBy).distinct().toList();

		assertThat(installedBy).hasSize(1).doesNotContain("ledger_app");
	}

}
