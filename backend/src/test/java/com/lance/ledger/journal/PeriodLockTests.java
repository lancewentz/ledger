package com.lance.ledger.journal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.LocalDate;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;
import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.auth.TestAuth;
import com.lance.ledger.business.TestBusinesses;

/**
 * R11, the lock date (DESIGN.md §5.5, §6.5, Phase 9), and R12, the latest entry date: postings and reversals dated on or before it are rejected by the
 * service (422 {@code period-locked}) and by the numbering trigger, even for the table owner; and a posting and a
 * lock-date change in one business are serialized.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class PeriodLockTests {

	private static final String PROBLEMS = "https://ledger.example/problems/";

	private static final LocalDate LOCKED_THROUGH = LocalDate.of(2025, 12, 31);

	@Autowired
	WebApplicationContext context;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	JdbcConnectionDetails db;

	long business;
	long admin;
	MockMvc mvc;
	long cash;
	long revenue;

	@BeforeEach
	void businessWithTwoAccounts() throws Exception {
		business = TestBusinesses.create(jdbc);
		admin = TestBusinesses.adminOf(jdbc, business);
		mvc = TestAuth.mvcAs(context, admin);
		cash = account("1000", "ASSET");
		revenue = account("4000", "REVENUE");
	}

	@Test
	void postingOnOrBeforeTheLockDateIs422AndTheDayAfterWorks() throws Exception {
		lockThrough(LOCKED_THROUGH);

		postEntry(mvc, LOCKED_THROUGH)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "period-locked"))
			.andExpect(jsonPath("$.lockedThrough").value(LOCKED_THROUGH.toString()));
		postEntry(mvc, LOCKED_THROUGH.minusYears(3)).andExpect(status().isUnprocessableContent());
		postEntry(mvc, LOCKED_THROUGH.plusDays(1)).andExpect(status().isCreated());
	}

	@Test
	void r12PostingAfterTheEndOfNextFiscalYearIs422() throws Exception {
		// December year end (the default): the limit is 31 December of next year.
		var latest = LocalDate.of(LocalDate.now().getYear() + 1, 12, 31);

		postEntry(mvc, latest.plusDays(1))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "date-too-far-ahead"))
			.andExpect(jsonPath("$.latestDate").value(latest.toString()));
		postEntry(mvc, latest).andExpect(status().isCreated());
	}

	@Test
	void aLockedEntryCanBeReversedOnlyWithALaterDate() throws Exception {
		var entryId = id(postEntry(mvc, LOCKED_THROUGH.minusMonths(1)).andExpect(status().isCreated()));
		lockThrough(LOCKED_THROUGH);
		var reverse = "/api/v1/businesses/%d/journal-entries/%d/reverse".formatted(business, entryId);

		mvc.perform(post(reverse).contentType(MediaType.APPLICATION_JSON)
			.content("{\"entryDate\": \"%s\"}".formatted(LOCKED_THROUGH)))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "period-locked"));
		mvc.perform(post(reverse).contentType(MediaType.APPLICATION_JSON)
			.content("{\"entryDate\": \"%s\"}".formatted(LOCKED_THROUGH.plusDays(1))))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.reversesEntryId").value(entryId));
	}

	@Test
	void movingTheLockDateBackReopensThePeriod() throws Exception {
		var december = LocalDate.of(2025, 12, 15);
		lockThrough(LOCKED_THROUGH);
		postEntry(mvc, december).andExpect(status().isUnprocessableContent());

		lockThrough(LocalDate.of(2025, 11, 30));
		postEntry(mvc, december).andExpect(status().isCreated());

		lockThrough(null);
		postEntry(mvc, LocalDate.of(2020, 1, 1)).andExpect(status().isCreated());
	}

	@Test
	void theTriggerRejectsLockedDatesEvenForTheTableOwner() {
		jdbc.update("UPDATE business SET locked_through = ? WHERE id = ?", LOCKED_THROUGH, business);

		assertThatThrownBy(() -> TestBusinesses.asOwner(db, owner -> owner.update("""
				INSERT INTO journal_entry (business_id, entry_date, description, created_by)
				VALUES (?, ?, 'Backdated by hand', ?)""", business, LOCKED_THROUGH, admin)))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("on or before the lock date");

		// The day after is open: one statement, so the deferred balance check sees the entry with both lines.
		var inserted = TestBusinesses.asOwner(db, owner -> owner.update("""
				WITH e AS (INSERT INTO journal_entry (business_id, entry_date, description, created_by)
				           VALUES (?, ?, 'By hand', ?) RETURNING id, business_id)
				INSERT INTO journal_line (business_id, entry_id, line_number, account_id, debit, credit)
				SELECT e.business_id, e.id, l.n, l.account_id, l.debit, l.credit
				  FROM e, (VALUES (1, ?::bigint, 5.00, 0.00), (2, ?::bigint, 0.00, 5.00)) AS l(n, account_id, debit, credit)
				""", business, LOCKED_THROUGH.plusDays(1), admin, cash, revenue));
		assertThat(inserted).isEqualTo(2);
	}

	/**
	 * DESIGN.md §9: a lock-date change holds the business row while it is uncommitted. A posting dated inside the new
	 * lock period passes the service check (it still sees the old, empty lock date) and then waits for the row in the
	 * numbering trigger. Once the lock change commits, the trigger reads the new lock date and rejects the posting, and
	 * the error still reaches the client as 422 {@code period-locked}.
	 */
	@Test
	void aPostingWaitingOnALockDateChangeIsRejectedOnceTheLockCommits() throws Exception {
		var pool = Executors.newSingleThreadExecutor();
		var lockChange = TestBusinesses.ownerDataSource(db);
		try {
			var connection = lockChange.getConnection();
			connection.setAutoCommit(false);
			try (var statement = connection.prepareStatement("UPDATE business SET locked_through = ? WHERE id = ?")) {
				statement.setObject(1, LOCKED_THROUGH);
				statement.setLong(2, business);
				statement.executeUpdate();
			}

			var posting = pool.submit(() -> postEntry(mvc, LOCKED_THROUGH).andReturn().getResponse());
			awaitPostingBlockedOnTheBusinessRow();
			connection.commit();

			var response = posting.get(30, TimeUnit.SECONDS);
			assertThat(response.getStatus()).isEqualTo(422);
			assertThat((String) JsonPath.read(response.getContentAsString(), "$.type"))
				.isEqualTo(PROBLEMS + "period-locked");
		}
		finally {
			lockChange.destroy();
			pool.shutdownNow();
		}
		assertThat(jdbc.queryForObject("SELECT next_entry_number FROM business WHERE id = ?", Long.class, business))
			.as("the rejected posting used no number").isEqualTo(1L);
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	private void awaitPostingBlockedOnTheBusinessRow() throws InterruptedException {
		var deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
		while (System.nanoTime() < deadline) {
			Integer waiting = TestBusinesses.asOwner(db, owner -> owner.queryForObject("""
					SELECT count(*) FROM pg_stat_activity
					 WHERE wait_event_type = 'Lock' AND query ILIKE '%insert into journal_entry%'""", Integer.class));
			if (waiting != null && waiting > 0) {
				return;
			}
			Thread.sleep(50);
		}
		throw new AssertionError("the posting never waited for the business row");
	}

	private void lockThrough(LocalDate date) throws Exception {
		mvc.perform(put(TestBusinesses.path(business) + "/settings").contentType(MediaType.APPLICATION_JSON)
			.content("{\"fiscalYearEndMonth\": 12, \"retainedEarningsAccountId\": null, \"lockedThrough\": %s}"
				.formatted(date == null ? "null" : "\"" + date + "\"")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.lockedThrough", date == null ? nullValue() : equalTo(date.toString())));
		mvc.perform(get(TestBusinesses.path(business) + "/settings"))
			.andExpect(jsonPath("$.lockedThroughChangedBy.id").value(admin));
	}

	private ResultActions postEntry(MockMvc as, LocalDate date) throws Exception {
		return as.perform(post(TestBusinesses.path(business) + "/journal-entries").contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"entryDate": "%s", "description": "Sale", "lines": [
					  {"accountId": %d, "debit": "10.00"},
					  {"accountId": %d, "credit": "10.00"}]}
					""".formatted(date, cash, revenue)));
	}

	private long account(String code, String type) throws Exception {
		return id(mvc.perform(post(TestBusinesses.path(business) + "/accounts").contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\": \"%s\", \"name\": \"Account %s\", \"type\": \"%s\"}".formatted(code, code, type)))
			.andExpect(status().isCreated()));
	}

	private static long id(ResultActions result) throws Exception {
		return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
	}

}
