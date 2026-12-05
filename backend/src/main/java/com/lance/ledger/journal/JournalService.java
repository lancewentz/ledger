package com.lance.ledger.journal;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.account.Account;
import com.lance.ledger.account.AccountRepository;
import com.lance.ledger.auth.AppUser;
import com.lance.ledger.auth.AppUserRepository;
import com.lance.ledger.auth.CurrentUser;
import com.lance.ledger.business.CurrentBusiness;
import com.lance.ledger.business.SettingsService;
import com.lance.ledger.common.BadRequestException;
import com.lance.ledger.common.BusinessRuleException;
import com.lance.ledger.common.ConflictException;
import com.lance.ledger.common.FiscalYear;
import com.lance.ledger.common.Money;
import com.lance.ledger.common.NotFoundException;
import com.lance.ledger.common.Search;

/**
 * Posting rules (DESIGN.md §5.2), always within the current business. The service checks R1–R4 and R6 and reports them as 422; the database enforces R1–R5
 * and R7–R9 again underneath:
 * <ul>
 * <li>R1 at least two lines; R2 exactly one side per line; R3 non-negative, 2 decimals; R4 debits = credits;</li>
 * <li>R5 no update or delete: there are no such methods, the entities are {@code @Immutable}, and V4 triggers reject
 * them;</li>
 * <li>R6 new entries post only to active accounts. Reversals are exempt, so an entry on an account that was later
 * deactivated can still be corrected;</li>
 * <li>R8 an entry is reversed at most once (409); R9 entry numbers come from the business's counter;</li>
 * <li>R10 lines post only to accounts of the entry's business: an account of another business is reported exactly like
 * an unknown one (422), and composite foreign keys reject it again in the database;</li>
 * <li>R11 entries, reversals included, must be dated after the business's lock date (422 {@code period-locked}); the
 * numbering trigger checks it again while holding the business row lock.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class JournalService {

	private static final int DESCRIPTION_MAX = 500;

	private final JournalEntryRepository entries;
	private final AccountRepository accounts;
	private final CurrentUser currentUser;
	private final CurrentBusiness currentBusiness;
	private final SettingsService settings;
	private final AppUserRepository users;
	private final Clock clock;

	public JournalService(JournalEntryRepository entries, AccountRepository accounts, CurrentUser currentUser,
			CurrentBusiness currentBusiness, SettingsService settings, AppUserRepository users, Clock clock) {
		this.entries = entries;
		this.accounts = accounts;
		this.currentUser = currentUser;
		this.currentBusiness = currentBusiness;
		this.settings = settings;
		this.users = users;
		this.clock = clock;
	}

	public Page<JournalEntrySummary> list(LocalDate from, LocalDate to, Long accountId, String q, Pageable pageable) {
		if (from != null && to != null && from.isAfter(to)) {
			throw new BadRequestException("'from' (" + from + ") is after 'to' (" + to + ").");
		}
		var page = entries.search(currentBusiness.id(), from, to, accountId, Search.likePattern(q), pageable);
		var ids = page.map(JournalEntry::getId).getContent();
		Map<Long, BigDecimal> totals = ids.isEmpty() ? Map.of()
				: entries.totals(ids).stream().collect(Collectors.toMap(
						JournalEntryRepository.EntryTotal::getEntryId, JournalEntryRepository.EntryTotal::getTotal));
		return page.map(e -> new JournalEntrySummary(e.getId(), e.getEntryNumber(), e.getEntryDate(),
				e.getDescription(), e.getReference(), e.getReversesEntryId(),
				Money.format(totals.getOrDefault(e.getId(), BigDecimal.ZERO))));
	}

	public JournalEntryResponse get(long id) {
		return toResponse(find(id));
	}

	@Transactional
	public JournalEntryResponse post(JournalEntryRequest request) {
		var lines = request.lines();
		if (lines.size() < 2) {
			throw new BusinessRuleException("too-few-lines", "Journal entry needs at least two lines",
					"A journal entry must have at least 2 lines; this one has " + lines.size() + ".");
		}

		var debits = BigDecimal.ZERO.setScale(2);
		var credits = BigDecimal.ZERO.setScale(2);
		var amounts = new BigDecimal[lines.size()][];
		for (int i = 0; i < lines.size(); i++) {
			var line = lines.get(i);
			var debit = amount(line.debit(), i + 1);
			var credit = amount(line.credit(), i + 1);
			if ((debit.signum() > 0) == (credit.signum() > 0)) {
				throw new BusinessRuleException("invalid-line", "Line must be a debit or a credit",
						"Line " + (i + 1) + " must have exactly one of debit or credit greater than zero.");
			}
			amounts[i] = new BigDecimal[] { debit, credit };
			debits = debits.add(debit);
			credits = credits.add(credit);
		}
		if (debits.compareTo(credits) != 0) {
			throw new UnbalancedEntryException(debits, credits);
		}

		requirePostableDate(request.entryDate());

		var byId = loadAccounts(lines.stream().map(JournalLineRequest::accountId).toList());
		for (int i = 0; i < lines.size(); i++) {
			var accountId = lines.get(i).accountId();
			var account = byId.get(accountId);
			if (account == null) {
				throw new BusinessRuleException("unknown-account", "Account does not exist",
						"Line " + (i + 1) + " posts to account " + accountId + ", which does not exist.");
			}
			if (!account.isActive()) {
				throw new BusinessRuleException("inactive-account", "Account is inactive",
						"Line " + (i + 1) + " posts to account " + account.getCode()
								+ ", which is inactive. Reactivate it first.");
			}
		}

		var entry = new JournalEntry(currentBusiness.id(), request.entryDate(), request.description().strip(),
				blankToNull(request.reference()), null, currentUser.id());
		for (int i = 0; i < lines.size(); i++) {
			var line = lines.get(i);
			entry.addLine(line.accountId(), amounts[i][0], amounts[i][1], blankToNull(line.memo()));
		}
		return toResponse(persist(entry), byId);
	}

	@Transactional
	public JournalEntryResponse reverse(long id, ReverseRequest request) {
		var original = find(id);
		var existing = entries.findReversalIdOf(id);
		if (existing.isPresent()) {
			throw alreadyReversed(original, existing.get());
		}

		var date = request != null && request.entryDate() != null ? request.entryDate() : LocalDate.now(clock);
		requirePostableDate(date);
		var description = request != null && request.description() != null && !request.description().isBlank()
				? request.description().strip()
				: truncate("Reversal of entry #" + original.getEntryNumber() + ": " + original.getDescription());

		var reversal = new JournalEntry(original.getBusinessId(), date, description, original.getReference(), original.getId(),
				currentUser.id());
		for (var line : original.getLines()) {
			reversal.addLine(line.getAccountId(), line.getCredit(), line.getDebit(), line.getMemo());
		}
		return toResponse(persist(reversal));
	}

	/**
	 * Inserts the entry and its lines, then runs the deferred database balance checks immediately, so a violation the
	 * service missed is reported inside the request as a {@code DataIntegrityViolationException}.
	 */
	private JournalEntry persist(JournalEntry entry) {
		var saved = entries.saveAndFlush(entry);
		entries.checkBalanceConstraintsNow();
		return saved;
	}

	/**
	 * R11: a reversal of an entry in a locked period is allowed, as long as the reversal itself is dated later. R12: no
	 * date after the end of the next fiscal year, which catches typos like 2062 for 2026.
	 */
	private void requirePostableDate(LocalDate date) {
		var yearEnd = settings.yearEnd(currentBusiness.id());
		var lockedThrough = yearEnd.lockedThrough();
		if (lockedThrough != null && !date.isAfter(lockedThrough)) {
			throw new PeriodLockedException(date, lockedThrough);
		}
		var latest = latestEntryDate(LocalDate.now(clock), yearEnd.fiscalYearEndMonth());
		if (date.isAfter(latest)) {
			throw new DateTooFarAheadException(date, latest);
		}
	}

	/** R12: the last day of the fiscal year after the one containing {@code today}. */
	static LocalDate latestEntryDate(LocalDate today, int fiscalYearEndMonth) {
		var current = FiscalYear.containing(today, fiscalYearEndMonth);
		return FiscalYear.containing(current.end().plusDays(1), fiscalYearEndMonth).end();
	}

	private JournalEntry find(long id) {
		return entries.findWithLinesByIdAndBusinessId(id, currentBusiness.id()).orElseThrow(() -> new NotFoundException("Journal entry", id));
	}

	/** Null means zero. Bean validation already rejects the rest, but unit tests and other callers bypass it (R3). */
	private static BigDecimal amount(BigDecimal value, int lineNumber) {
		if (value == null) {
			return BigDecimal.ZERO.setScale(2);
		}
		if (value.signum() < 0) {
			throw invalidAmount(lineNumber, value, "is negative");
		}
		try {
			return value.setScale(2);
		}
		catch (ArithmeticException ex) {
			throw invalidAmount(lineNumber, value, "has more than 2 decimal places");
		}
	}

	private static BusinessRuleException invalidAmount(int lineNumber, BigDecimal value, String problem) {
		return new BusinessRuleException("invalid-amount", "Invalid amount",
				"Line " + lineNumber + ": amount " + value.toPlainString() + " " + problem + ".");
	}

	private static ConflictException alreadyReversed(JournalEntry original, long reversalId) {
		return new ConflictException("entry-already-reversed", "Journal entry already reversed",
				"Entry #" + original.getEntryNumber() + " has already been reversed by entry " + reversalId + ".");
	}

	private Map<Long, Account> loadAccounts(List<Long> ids) {
		return accounts.findAllByBusinessIdAndIdIn(currentBusiness.id(), new LinkedHashSet<>(ids)).stream()
			.collect(Collectors.toMap(Account::getId, Function.identity()));
	}

	private JournalEntryResponse toResponse(JournalEntry e) {
		return toResponse(e, loadAccounts(e.getLines().stream().map(JournalLine::getAccountId).toList()));
	}

	private JournalEntryResponse toResponse(JournalEntry e, Map<Long, Account> byId) {
		var lines = e.getLines().stream().map(l -> {
			var account = byId.get(l.getAccountId());
			return new JournalLineResponse(l.getLineNumber(), l.getAccountId(),
					account == null ? null : account.getCode(), account == null ? null : account.getName(),
					Money.format(l.getDebit()), Money.format(l.getCredit()), l.getMemo());
		}).toList();
		return new JournalEntryResponse(e.getId(), e.getEntryNumber(), e.getEntryDate(), e.getDescription(),
				e.getReference(), e.getReversesEntryId(), entries.findReversalIdOf(e.getId()).orElse(null),
				Money.format(e.total()), e.getCreatedBy(),
				users.findById(e.getCreatedBy()).map(AppUser::getDisplayName).orElse(null), e.getCreatedAt(), lines);
	}

	private static String blankToNull(String s) {
		return s == null || s.isBlank() ? null : s.strip();
	}

	private static String truncate(String s) {
		return s.length() <= DESCRIPTION_MAX ? s : s.substring(0, DESCRIPTION_MAX - 1) + "…";
	}

}
