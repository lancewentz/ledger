package com.lance.ledger.account;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AccountServiceTests {

	@Test
	void likePatternMatchesEverythingWhenBlank() {
		assertThat(AccountService.likePattern(null)).isEqualTo("%");
		assertThat(AccountService.likePattern("  ")).isEqualTo("%");
	}

	@Test
	void likePatternLowercasesTrimsAndEscapesWildcards() {
		assertThat(AccountService.likePattern(" Cash ")).isEqualTo("%cash%");
		assertThat(AccountService.likePattern("50%_off!")).isEqualTo("%50!%!_off!!%");
	}

}
