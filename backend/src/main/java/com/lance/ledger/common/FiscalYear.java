package com.lance.ledger.common;

import java.time.LocalDate;
import java.time.Month;
import java.util.Objects;

/**
 * A business's fiscal year (DESIGN.md §5.5): it ends on the last day of the year-end month and is named by the calendar
 * year it ends in (a year ending 2027-06-30 is FY2027). Pure date arithmetic, no time zones.
 *
 * @param start first day
 * @param end last day
 */
public record FiscalYear(LocalDate start, LocalDate end) {

	public FiscalYear {
		Objects.requireNonNull(start, "start");
		Objects.requireNonNull(end, "end");
	}

	/** The fiscal year containing {@code date}, for a year ending in {@code endMonth} (1-12). */
	public static FiscalYear containing(LocalDate date, int endMonth) {
		var start = startOf(date, endMonth);
		return new FiscalYear(start, start.plusYears(1).minusDays(1));
	}

	/**
	 * {@code fyStart(date)}: the first day of the month after the year-end month, in the latest year where that day is
	 * on or before {@code date}. With a June year end, 2027-03-15 gives 2026-07-01 and 2027-07-01 gives 2027-07-01.
	 */
	public static LocalDate startOf(LocalDate date, int endMonth) {
		Objects.requireNonNull(date, "date");
		var startMonth = Month.of(endMonth).plus(1);
		var start = LocalDate.of(date.getYear(), startMonth, 1);
		return start.isAfter(date) ? start.minusYears(1) : start;
	}

	/** The calendar year the fiscal year ends in, which names it (FY2027). */
	public int name() {
		return end.getYear();
	}

}
