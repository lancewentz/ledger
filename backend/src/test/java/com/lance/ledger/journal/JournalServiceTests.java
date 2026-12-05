package com.lance.ledger.journal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.lance.ledger.account.Account;
import com.lance.ledger.account.AccountRepository;
import com.lance.ledger.business.SettingsService;
import com.lance.ledger.business.YearEndSettings;
import com.lance.ledger.common.ApiException;
import com.lance.ledger.common.BadRequestException;
import com.lance.ledger.auth.AppUserRepository;
import com.lance.ledger.common.BusinessRuleException;
import com.lance.ledger.common.ConflictException;
import com.lance.ledger.common.NotFoundException;

/** Unit tests for the posting rules (DESIGN.md §5.2) with the repositories mocked. */
class JournalServiceTests {

	private static final long USER = 7L;
	private static final long BUSINESS = 3L;
	private static final LocalDate TODAY = LocalDate.of(2026, 11, 23);
	private static final LocalDate DATE = LocalDate.of(2026, 11, 20);

	JournalEntryRepository entries = mock(JournalEntryRepository.class);
	AccountRepository accounts = mock(AccountRepository.class);
	SettingsService settings = mock(SettingsService.class);
	AppUserRepository users = mock(AppUserRepository.class);
	JournalService service = new JournalService(entries, accounts, () -> USER, () -> BUSINESS, settings, users,
			Clock.fixed(TODAY.atStartOfDay(ZoneOffset.UTC).toInstant(), ZoneOffset.UTC));

	Account cash = account(1L, "1000", true);
	Account rent = account(2L, "5000", true);
	Account closed = account(3L, "5900", false);

	@BeforeEach
	void stubs() {
		when(accounts.findAllByBusinessIdAndIdIn(eq(BUSINESS), any())).thenReturn(List.of(cash, rent, closed));
		when(entries.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
		lockThrough(null);
	}

	// --- R1 ----------------------------------------------------------------------------------------------------------

	@Test
	void r1RejectsFewerThanTwoLines() {
		assertRule(() -> service.post(request()), "too-few-lines");
		assertRule(() -> service.post(request(line(1, "10.00", null))), "too-few-lines");
		verify(entries, never()).saveAndFlush(any());
	}

	// --- R2 ----------------------------------------------------------------------------------------------------------

	@Test
	void r2RejectsLineWithBothSides() {
		assertRule(() -> service.post(request(line(2, "10.00", "10.00"), line(1, null, "0.00"))), "invalid-line");
	}

	@Test
	void r2RejectsLineWithNeitherSide() {
		assertRule(() -> service.post(request(line(2, "10.00", null), line(1, null, "10.00"), line(1, "0.00", null))),
				"invalid-line");
	}

	// --- R3 ----------------------------------------------------------------------------------------------------------

	@Test
	void r3RejectsNegativeAmount() {
		assertRule(() -> service.post(request(line(2, "-10.00", null), line(1, null, "-10.00"))), "invalid-amount");
	}

	@Test
	void r3RejectsMoreThanTwoDecimalsInsteadOfRounding() {
		assertRule(() -> service.post(request(line(2, "10.005", null), line(1, null, "10.005"))), "invalid-amount");
	}

	@Test
	void r3NormalizesWholeAmountsToTwoDecimals() {
		var response = service.post(request(line(2, "1500", null), line(1, null, "1500.0")));
		assertThat(response.lines()).extracting(JournalLineResponse::debit).containsExactly("1500.00", "0.00");
		assertThat(response.lines()).extracting(JournalLineResponse::credit).containsExactly("0.00", "1500.00");
		assertThat(response.total()).isEqualTo("1500.00");
	}

	// --- R4 ----------------------------------------------------------------------------------------------------------

	@Test
	void r4RejectsUnbalancedEntryWithBothTotals() {
		assertThatThrownBy(() -> service.post(request(line(2, "1500.00", null), line(1, null, "1400.00"))))
			.isInstanceOfSatisfying(UnbalancedEntryException.class, ex -> {
				var problem = ex.toProblemDetail();
				assertThat(problem.getStatus()).isEqualTo(422);
				assertThat(problem.getType()).hasToString(ApiException.PROBLEM_TYPE_BASE + "unbalanced-entry");
				assertThat(problem.getDetail())
					.isEqualTo("Total debits (1500.00) do not equal total credits (1400.00).");
				assertThat(problem.getProperties()).containsEntry("totalDebits", "1500.00")
					.containsEntry("totalCredits", "1400.00");
			});
	}

	@Test
	void r4AcceptsManyLinesThatBalance() {
		var response = service.post(request(line(2, "100.10", null), line(2, "0.20", null), line(1, null, "100.30")));
		assertThat(response.total()).isEqualTo("100.30");
	}

	// --- R6 ----------------------------------------------------------------------------------------------------------

	@Test
	void r6RejectsInactiveAccount() {
		assertRule(() -> service.post(request(line(3, "10.00", null), line(1, null, "10.00"))), "inactive-account");
	}

	@Test
	void r6RejectsUnknownAccount() {
		assertRule(() -> service.post(request(line(99, "10.00", null), line(1, null, "10.00"))), "unknown-account");
	}

	// --- posting -----------------------------------------------------------------------------------------------------

	@Test
	void postSavesNumberedLinesAsCurrentUserThenChecksDatabaseConstraints() {
		var response = service.post(new JournalEntryRequest(DATE, "  November rent ", " ", List.of(
				line(2, "1500.00", null, " rent "), line(1, null, "1500.00", null))));

		var captor = ArgumentCaptor.forClass(JournalEntry.class);
		var order = inOrder(entries);
		order.verify(entries).saveAndFlush(captor.capture());
		order.verify(entries).checkBalanceConstraintsNow();

		var saved = captor.getValue();
		assertThat(saved.getBusinessId()).isEqualTo(BUSINESS);
		assertThat(saved.getLines()).extracting(JournalLine::getBusinessId).containsOnly(BUSINESS);
		assertThat(saved.getCreatedBy()).isEqualTo(USER);
		assertThat(saved.getDescription()).isEqualTo("November rent");
		assertThat(saved.getReference()).isNull();
		assertThat(saved.getReversesEntryId()).isNull();
		assertThat(saved.getLines()).extracting(JournalLine::getLineNumber).containsExactly((short) 1, (short) 2);
		assertThat(saved.getLines()).extracting(JournalLine::getMemo).containsExactly("rent", null);
		assertThat(response.lines()).extracting(JournalLineResponse::accountCode).containsExactly("5000", "1000");
	}

	// --- R8 / reversal -----------------------------------------------------------------------------------------------

	@Test
	void reverseSwapsEveryLineAndDefaultsDateAndDescription() {
		var original = original();
		when(entries.findWithLinesByIdAndBusinessId(10L, BUSINESS)).thenReturn(Optional.of(original));

		service.reverse(10L, null);

		var captor = ArgumentCaptor.forClass(JournalEntry.class);
		verify(entries).saveAndFlush(captor.capture());
		verify(entries).checkBalanceConstraintsNow();
		var reversal = captor.getValue();
		assertThat(reversal.getBusinessId()).isEqualTo(BUSINESS);
		assertThat(reversal.getEntryDate()).isEqualTo(TODAY);
		assertThat(reversal.getDescription()).startsWith("Reversal of entry #").endsWith(": November rent");
		assertThat(reversal.getReference()).isEqualTo("CHK 1042");
		assertThat(reversal.getCreatedBy()).isEqualTo(USER);
		assertThat(reversal.getLines()).hasSize(2);
		// original: line 1 credits cash 1500, line 2 debits rent 1500
		assertThat(reversal.getLines().get(0).getAccountId()).isEqualTo(1L);
		assertThat(reversal.getLines().get(0).getDebit()).isEqualByComparingTo("1500.00");
		assertThat(reversal.getLines().get(0).getCredit()).isEqualByComparingTo("0.00");
		assertThat(reversal.getLines().get(1).getAccountId()).isEqualTo(2L);
		assertThat(reversal.getLines().get(1).getDebit()).isEqualByComparingTo("0.00");
		assertThat(reversal.getLines().get(1).getCredit()).isEqualByComparingTo("1500.00");
	}

	@Test
	void reverseUsesGivenDateAndDescription() {
		when(entries.findWithLinesByIdAndBusinessId(10L, BUSINESS)).thenReturn(Optional.of(original()));

		service.reverse(10L, new ReverseRequest(LocalDate.of(2026, 12, 1), " Wrong amount "));

		var captor = ArgumentCaptor.forClass(JournalEntry.class);
		verify(entries).saveAndFlush(captor.capture());
		assertThat(captor.getValue().getEntryDate()).isEqualTo(LocalDate.of(2026, 12, 1));
		assertThat(captor.getValue().getDescription()).isEqualTo("Wrong amount");
	}

	@Test
	void reverseIsAllowedWhenAnAccountWasDeactivatedSincePosting() {
		var original = new JournalEntry(BUSINESS, DATE, "Closed account", null, null, USER);
		original.addLine(3L, new BigDecimal("10.00"), new BigDecimal("0.00"), null);
		original.addLine(1L, new BigDecimal("0.00"), new BigDecimal("10.00"), null);
		when(entries.findWithLinesByIdAndBusinessId(10L, BUSINESS)).thenReturn(Optional.of(original));

		var response = service.reverse(10L, null);

		assertThat(response.lines()).extracting(JournalLineResponse::accountCode).containsExactly("5900", "1000");
	}

	@Test
	void r8RejectsSecondReversal() {
		when(entries.findWithLinesByIdAndBusinessId(10L, BUSINESS)).thenReturn(Optional.of(original()));
		when(entries.findReversalIdOf(10L)).thenReturn(Optional.of(11L));

		assertThatThrownBy(() -> service.reverse(10L, null))
			.isInstanceOfSatisfying(ConflictException.class, ex -> assertThat(ex.toProblemDetail().getType())
				.hasToString(ApiException.PROBLEM_TYPE_BASE + "entry-already-reversed"));
		verify(entries, never()).saveAndFlush(any());
	}

	@Test
	void reverseOfMissingEntryIs404() {
		assertThatThrownBy(() -> service.reverse(404L, null)).isInstanceOf(NotFoundException.class);
	}

	// --- R11 ---------------------------------------------------------------------------------------------------------

	@Test
	void r11RejectsAnEntryOnOrBeforeTheLockDate() {
		lockThrough(DATE);

		assertThatThrownBy(() -> service.post(request(line(2, "10.00", null), line(1, null, "10.00"))))
			.isInstanceOfSatisfying(BusinessRuleException.class, ex -> {
				var problem = ex.toProblemDetail();
				assertThat(problem.getType()).hasToString(ApiException.PROBLEM_TYPE_BASE + "period-locked");
				assertThat(problem.getProperties()).containsEntry("lockedThrough", DATE.toString());
			});
		lockThrough(DATE.plusDays(5));
		assertRule(() -> service.post(request(line(2, "10.00", null), line(1, null, "10.00"))), "period-locked");
		verify(entries, never()).saveAndFlush(any());
	}

	@Test
	void r11AllowsAnEntryTheDayAfterTheLockDate() {
		lockThrough(DATE.minusDays(1));

		service.post(request(line(2, "10.00", null), line(1, null, "10.00")));

		verify(entries).saveAndFlush(any());
	}

	@Test
	void r11RejectsAReversalDatedInALockedPeriodButAllowsALaterOne() {
		when(entries.findWithLinesByIdAndBusinessId(10L, BUSINESS)).thenReturn(Optional.of(original()));
		lockThrough(DATE);

		assertRule(() -> service.reverse(10L, new ReverseRequest(DATE, null)), "period-locked");
		verify(entries, never()).saveAndFlush(any());

		// The original is in the locked period; the reversal (today by default) is not.
		service.reverse(10L, null);
		var captor = ArgumentCaptor.forClass(JournalEntry.class);
		verify(entries).saveAndFlush(captor.capture());
		assertThat(captor.getValue().getEntryDate()).isEqualTo(TODAY);
	}

	@Test
	void r11ChecksTheDefaultReversalDateToo() {
		when(entries.findWithLinesByIdAndBusinessId(10L, BUSINESS)).thenReturn(Optional.of(original()));
		lockThrough(TODAY);

		assertRule(() -> service.reverse(10L, null), "period-locked");
	}

	// --- R12 ---------------------------------------------------------------------------------------------------------

	@Test
	void r12LatestDateIsTheEndOfNextFiscalYear() {
		assertThat(JournalService.latestEntryDate(TODAY, 12)).isEqualTo(LocalDate.of(2027, 12, 31));
		assertThat(JournalService.latestEntryDate(LocalDate.of(2026, 12, 31), 12)).isEqualTo(LocalDate.of(2027, 12, 31));
		assertThat(JournalService.latestEntryDate(LocalDate.of(2027, 1, 1), 12)).isEqualTo(LocalDate.of(2028, 12, 31));
		// June year end: today is in FY2027 (to 2027-06-30), so the limit is the end of FY2028.
		assertThat(JournalService.latestEntryDate(TODAY, 6)).isEqualTo(LocalDate.of(2028, 6, 30));
		// February year end: the next fiscal year ends on a leap day, then not.
		assertThat(JournalService.latestEntryDate(LocalDate.of(2026, 3, 1), 2)).isEqualTo(LocalDate.of(2028, 2, 29));
		assertThat(JournalService.latestEntryDate(LocalDate.of(2027, 3, 1), 2)).isEqualTo(LocalDate.of(2029, 2, 28));
	}

	@Test
	void r12RejectsAnEntryAfterTheEndOfNextFiscalYear() {
		var tooLate = new JournalEntryRequest(LocalDate.of(2028, 1, 1), "Typo year", null,
				List.of(line(2, "10.00", null), line(1, null, "10.00")));

		assertThatThrownBy(() -> service.post(tooLate)).isInstanceOfSatisfying(BusinessRuleException.class, ex -> {
			var problem = ex.toProblemDetail();
			assertThat(problem.getType()).hasToString(ApiException.PROBLEM_TYPE_BASE + "date-too-far-ahead");
			assertThat(problem.getProperties()).containsEntry("latestDate", "2027-12-31");
		});
		verify(entries, never()).saveAndFlush(any());

		service.post(new JournalEntryRequest(LocalDate.of(2027, 12, 31), "Last allowed day", null,
				List.of(line(2, "10.00", null), line(1, null, "10.00"))));
		verify(entries).saveAndFlush(any());
	}

	@Test
	void r12AppliesToReversals() {
		when(entries.findWithLinesByIdAndBusinessId(10L, BUSINESS)).thenReturn(Optional.of(original()));

		assertRule(() -> service.reverse(10L, new ReverseRequest(LocalDate.of(2028, 1, 1), null)), "date-too-far-ahead");
		verify(entries, never()).saveAndFlush(any());
	}

	// --- list --------------------------------------------------------------------------------------------------------

	@Test
	void listRejectsFromAfterTo() {
		assertThatThrownBy(() -> service.list(LocalDate.of(2026, 12, 1), DATE, null, null, null))
			.isInstanceOf(BadRequestException.class);
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	private void lockThrough(LocalDate lockedThrough) {
		when(settings.yearEnd(BUSINESS)).thenReturn(new YearEndSettings(12, null, lockedThrough));
	}

	private static Account account(long id, String code, boolean active) {
		var account = mock(Account.class);
		when(account.getId()).thenReturn(id);
		when(account.getCode()).thenReturn(code);
		when(account.getName()).thenReturn("Account " + code);
		when(account.isActive()).thenReturn(active);
		return account;
	}

	private static JournalEntry original() {
		var entry = new JournalEntry(BUSINESS, DATE, "November rent", "CHK 1042", null, USER);
		entry.addLine(1L, new BigDecimal("0.00"), new BigDecimal("1500.00"), null);
		entry.addLine(2L, new BigDecimal("1500.00"), new BigDecimal("0.00"), null);
		return entry;
	}

	private static JournalEntryRequest request(JournalLineRequest... lines) {
		return new JournalEntryRequest(DATE, "Test entry", null, List.of(lines));
	}

	private static JournalLineRequest line(long accountId, String debit, String credit) {
		return line(accountId, debit, credit, null);
	}

	private static JournalLineRequest line(long accountId, String debit, String credit, String memo) {
		return new JournalLineRequest(accountId, debit == null ? null : new BigDecimal(debit),
				credit == null ? null : new BigDecimal(credit), memo);
	}

	private static void assertRule(Runnable call, String type) {
		assertThatThrownBy(call::run).isInstanceOfSatisfying(BusinessRuleException.class,
				ex -> assertThat(ex.toProblemDetail().getType()).hasToString(ApiException.PROBLEM_TYPE_BASE + type));
	}

}
