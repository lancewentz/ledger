package com.lance.ledger.journal;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.auth.CurrentUser;
import com.lance.ledger.business.BusinessContext;
import com.lance.ledger.business.TestBusinesses;

/** R9 under concurrency (DESIGN.md §9): simultaneous postings in one business get consecutive numbers, no gaps. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class EntryNumberingConcurrencyTests {

	/** Below the pool size (10), so threads wait on the business row lock, not for a connection. */
	private static final int POSTINGS = 8;

	@Autowired
	JournalService journal;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	CurrentUser currentUser;

	@Test
	void concurrentPostingsInOneBusinessGetGaplessNumbers() throws Exception {
		long business = TestBusinesses.create(jdbc);
		long[] accounts = BusinessContext.callAs(business, () -> tx.execute(s -> new long[] {
				account(business, "1000", "ASSET"), account(business, "4000", "REVENUE") }));

		// The placeholder user (until Phase 5b) is created on first use in a second connection; do that up front so
		// the posting threads don't each need two connections at once.
		currentUser.id();

		var start = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(POSTINGS);
		try {
			var futures = new ArrayList<Future<Long>>();
			for (int i = 0; i < POSTINGS; i++) {
				Callable<Long> post = () -> {
					start.await();
					return BusinessContext.callAs(business, () -> journal.post(new JournalEntryRequest(
							LocalDate.of(2026, 11, 20), "Concurrent", null, List.of(
									new JournalLineRequest(accounts[0], new BigDecimal("1.00"), null, null),
									new JournalLineRequest(accounts[1], null, new BigDecimal("1.00"), null))))
						.entryNumber());
				};
				futures.add(pool.submit(post));
			}
			start.countDown();

			var numbers = new ArrayList<Long>();
			for (var future : futures) {
				numbers.add(future.get(60, TimeUnit.SECONDS));
			}
			assertThat(numbers).containsExactlyInAnyOrderElementsOf(
					LongStream.rangeClosed(1, POSTINGS).boxed().toList());
		}
		finally {
			pool.shutdownNow();
		}
	}

	private long account(long business, String code, String type) {
		return jdbc.queryForObject(
				"INSERT INTO account (business_id, code, name, type) VALUES (?, ?, 'Concurrency', ?) RETURNING id",
				Long.class, business, code, type);
	}

}
