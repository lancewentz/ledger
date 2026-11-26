package com.lance.ledger.business;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Database side of business isolation (DESIGN.md §6.4):
 * <ul>
 * <li>every transaction carries the current business into PostgreSQL ({@link BusinessScopedTransactionManager});</li>
 * <li>Flyway gets its own connection as the database owner. The application pool switches each connection to the
 * {@code ledger_app} role ({@code spring.datasource.hikari.connection-init-sql}), which row-level security applies
 * to and which cannot run migrations.</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
class IsolationDataConfig {

	/** Replaces Spring Boot's default {@code JpaTransactionManager}, keeping its customizers. */
	@Bean
	PlatformTransactionManager transactionManager(ObjectProvider<TransactionManagerCustomizers> customizers) {
		var transactionManager = new BusinessScopedTransactionManager();
		customizers.ifAvailable(c -> c.customize(transactionManager));
		return transactionManager;
	}

	/**
	 * Migrations run as the owner on a plain connection, not through the pool. Uses the same URL and credentials as
	 * the application (including Testcontainers' service connection), so no extra configuration is needed.
	 */
	@Bean
	FlywayConfigurationCustomizer flywayRunsAsOwner(JdbcConnectionDetails db) {
		return configuration -> configuration.dataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword());
	}

}
