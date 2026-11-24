package com.lance.ledger.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

class SearchTests {

	@Test
	void likePatternMatchesEverythingWhenBlank() {
		assertThat(Search.likePattern(null)).isEqualTo("%");
		assertThat(Search.likePattern("  ")).isEqualTo("%");
	}

	@Test
	void likePatternLowercasesTrimsAndEscapesWildcards() {
		assertThat(Search.likePattern(" Cash ")).isEqualTo("%cash%");
		assertThat(Search.likePattern("50%_off!")).isEqualTo("%50!%!_off!!%");
	}

	@Test
	void requireSortableAcceptsAllowedAndUnsortedPages() {
		Search.requireSortable(PageRequest.of(0, 20), List.of("code"));
		Search.requireSortable(PageRequest.of(0, 20, Sort.by("code")), List.of("code"));
	}

	@Test
	void requireSortableRejectsUnknownProperty() {
		assertThatThrownBy(() -> Search.requireSortable(PageRequest.of(0, 20, Sort.by("code", "nope")),
				List.of("code")))
			.isInstanceOf(BadRequestException.class)
			.hasMessageContaining("'nope'");
	}

}
