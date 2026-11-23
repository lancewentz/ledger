package com.lance.ledger.common;

import java.math.BigDecimal;

/** Money helpers. Amounts are always {@link BigDecimal} with scale 2, and travel in JSON as strings (DESIGN.md §7). */
public final class Money {

	private Money() {
	}

	/**
	 * Formats an amount for JSON, for example {@code "1500.00"}. {@code setScale(2)} has no rounding mode on purpose:
	 * an amount with more than 2 decimals is a bug, and this throws rather than hide it.
	 */
	public static String format(BigDecimal amount) {
		return amount.setScale(2).toPlainString();
	}

}
