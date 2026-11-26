package com.lance.ledger.business;

import java.util.function.Supplier;

/**
 * Holds the current business for this thread. {@link BusinessAccessInterceptor} sets it for each
 * {@code /businesses/{businessId}/...} request after the access check, and {@link BusinessScopedTransactionManager}
 * copies it into the database ({@code app.business_id}) at the start of every transaction, which is what row-level
 * security filters on. Without it, accounting tables look empty.
 */
public final class BusinessContext {

	private static final ThreadLocal<Long> CURRENT = new ThreadLocal<>();

	private BusinessContext() {
	}

	/** The current business id, or null outside a business scope. */
	public static Long currentOrNull() {
		return CURRENT.get();
	}

	static long requireId() {
		var id = CURRENT.get();
		if (id == null) {
			throw new IllegalStateException("No business in scope: this code must run inside a "
					+ "/businesses/{businessId} request or BusinessContext.callAs");
		}
		return id;
	}

	/**
	 * Runs {@code work} with {@code businessId} as the current business, restoring the previous one afterwards. For
	 * code outside a web request, such as tests and startup jobs. Callers are responsible for having checked access.
	 */
	public static <T> T callAs(long businessId, Supplier<T> work) {
		var previous = CURRENT.get();
		CURRENT.set(businessId);
		try {
			return work.get();
		}
		finally {
			restore(previous);
		}
	}

	/** {@link #callAs} without a result. */
	public static void runAs(long businessId, Runnable work) {
		callAs(businessId, () -> {
			work.run();
			return null;
		});
	}

	/** Package-private: only the access check (and tests in this package) may enter a business without callAs. */
	static void set(long businessId) {
		CURRENT.set(businessId);
	}

	static void clear() {
		CURRENT.remove();
	}

	private static void restore(Long previous) {
		if (previous == null) {
			CURRENT.remove();
		}
		else {
			CURRENT.set(previous);
		}
	}

}
