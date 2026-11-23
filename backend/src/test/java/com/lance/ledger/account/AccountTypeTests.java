package com.lance.ledger.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Balance math by account type (DESIGN.md §5.1, §9). */
class AccountTypeTests {

	@ParameterizedTest
	@CsvSource({
			"ASSET,     DEBIT,  500.00, 200.00,  300.00",
			"EXPENSE,   DEBIT,  500.00, 200.00,  300.00",
			"LIABILITY, CREDIT, 500.00, 200.00, -300.00",
			"EQUITY,    CREDIT, 500.00, 200.00, -300.00",
			"REVENUE,   CREDIT, 200.00, 500.00,  300.00",
			"ASSET,     DEBIT,  0.00,   0.00,    0.00",
	})
	void balanceIsInTheNormalDirection(AccountType type, AccountType.NormalBalance normal, BigDecimal debits,
			BigDecimal credits, BigDecimal expected) {
		assertThat(type.normalBalance()).isEqualTo(normal);
		assertThat(type.balance(debits, credits)).isEqualByComparingTo(expected);
	}

}
