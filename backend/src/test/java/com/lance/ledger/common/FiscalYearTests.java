package com.lance.ledger.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.DateTimeException;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** {@code fyStart} for every year-end month, leap days and year boundaries (DESIGN.md §5.5, §9). */
class FiscalYearTests {

	@ParameterizedTest(name = "year end month {0}")
	@ValueSource(ints = { 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12 })
	void everyYearEndMonthStartsTheYearOnTheFirstOfTheNextMonth(int endMonth) {
		int startMonth = endMonth % 12 + 1;
		var firstDay = LocalDate.of(2027, startMonth, 1);

		// The first day of a fiscal year starts it; the day before belongs to the previous one.
		assertThat(FiscalYear.startOf(firstDay, endMonth)).isEqualTo(firstDay);
		assertThat(FiscalYear.startOf(firstDay.minusDays(1), endMonth)).isEqualTo(firstDay.minusYears(1));

		// Every day of the year maps to the same start, and the year ends on the last day of the year-end month.
		var year = FiscalYear.containing(firstDay, endMonth);
		for (var d = firstDay; !d.isAfter(year.end()); d = d.plusDays(1)) {
			assertThat(FiscalYear.startOf(d, endMonth)).as("%s", d).isEqualTo(firstDay);
		}
		assertThat(year.end().getMonthValue()).isEqualTo(endMonth);
		assertThat(year.end().plusDays(1).getDayOfMonth()).isEqualTo(1);
	}

	@ParameterizedTest(name = "{0} with year end month {1} is in {2} .. {3}")
	@CsvSource({
			// The examples in DESIGN.md §5.5
			"2027-03-15, 6, 2026-07-01, 2027-06-30",
			"2027-07-01, 6, 2027-07-01, 2028-06-30",
			// Calendar year
			"2026-01-01, 12, 2026-01-01, 2026-12-31",
			"2026-12-31, 12, 2026-01-01, 2026-12-31",
			// Year boundary with a January year end
			"2027-01-31, 1, 2026-02-01, 2027-01-31",
			"2027-02-01, 1, 2027-02-01, 2028-01-31",
			// Leap days: a February year end ends on the 29th in a leap year
			"2028-02-29, 2, 2027-03-01, 2028-02-29",
			"2028-03-01, 2, 2028-03-01, 2029-02-28",
			"2027-02-28, 2, 2026-03-01, 2027-02-28",
			// A leap day inside a fiscal year that ends later
			"2028-02-29, 6, 2027-07-01, 2028-06-30",
			"2024-02-29, 12, 2024-01-01, 2024-12-31",
	})
	void containingDate(LocalDate date, int endMonth, LocalDate start, LocalDate end) {
		var year = FiscalYear.containing(date, endMonth);

		assertThat(year.start()).isEqualTo(start);
		assertThat(year.end()).isEqualTo(end);
		assertThat(year.name()).isEqualTo(end.getYear());
	}

	@Test
	void rejectsAMonthOutsideOneToTwelve() {
		assertThatThrownBy(() -> FiscalYear.startOf(LocalDate.of(2026, 1, 1), 0)).isInstanceOf(DateTimeException.class);
		assertThatThrownBy(() -> FiscalYear.startOf(LocalDate.of(2026, 1, 1), 13)).isInstanceOf(DateTimeException.class);
	}

}
