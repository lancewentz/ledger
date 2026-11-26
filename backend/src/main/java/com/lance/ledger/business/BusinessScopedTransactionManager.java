package com.lance.ledger.business;

import java.sql.SQLException;

import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionDefinition;

/**
 * A {@link JpaTransactionManager} that tells PostgreSQL which business the transaction belongs to, by running
 * {@code set_config('app.business_id', id, true)} on the transaction's connection right after it begins. The setting
 * lasts until the transaction ends, so it never leaks to the next user of a pooled connection. Row-level security
 * (V6) filters every accounting table on it; with no business in scope nothing is set and those tables look empty.
 */
class BusinessScopedTransactionManager extends JpaTransactionManager {

	@Override
	protected void doBegin(Object transaction, TransactionDefinition definition) {
		super.doBegin(transaction, definition);
		var businessId = BusinessContext.currentOrNull();
		if (businessId == null) {
			return;
		}
		var connection = DataSourceUtils.getConnection(getRequiredDataSource());
		try (var ps = connection.prepareStatement("SELECT set_config('app.business_id', ?, true)")) {
			ps.setString(1, businessId.toString());
			ps.execute();
		}
		catch (SQLException ex) {
			throw new CannotCreateTransactionException("Could not set the business for the transaction", ex);
		}
	}

	private javax.sql.DataSource getRequiredDataSource() {
		var dataSource = getDataSource();
		if (dataSource == null) {
			throw new IllegalStateException("JpaTransactionManager has no DataSource; cannot set app.business_id");
		}
		return dataSource;
	}

}
