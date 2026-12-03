package com.lance.ledger.business;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.account.AccountRepository;
import com.lance.ledger.account.AccountType;
import com.lance.ledger.auth.CurrentUser;
import com.lance.ledger.auth.UserService;
import com.lance.ledger.common.BusinessRuleException;
import com.lance.ledger.common.FiscalYear;
import com.lance.ledger.common.NotFoundException;

/**
 * Year-end settings of a business (DESIGN.md §5.5, §7.5): fiscal year-end month, Retained Earnings account and lock
 * date. Callers have checked access (and, for changes, the business admin role). Account lookups go through row-level
 * security, so they must run with the business in scope.
 */
@Service
@Transactional(readOnly = true)
public class SettingsService {

	private final BusinessRepository businesses;
	private final AccountRepository accounts;
	private final UserService users;
	private final CurrentUser currentUser;
	private final Clock clock;

	public SettingsService(BusinessRepository businesses, AccountRepository accounts, UserService users,
			CurrentUser currentUser, Clock clock) {
		this.businesses = businesses;
		this.accounts = accounts;
		this.users = users;
		this.currentUser = currentUser;
		this.clock = clock;
	}

	/** The settings the journal (R11) and the reports (equity split) work from. */
	public YearEndSettings yearEnd(long businessId) {
		return YearEndSettings.of(find(businessId));
	}

	public SettingsResponse get(long businessId) {
		return toResponse(find(businessId));
	}

	/**
	 * Replaces the settings. The business row is locked first, so concurrent changes apply one after the other, and a
	 * new lock date waits for postings in progress (which lock the same row, R9/R11). The lock date's "changed" fields
	 * move only when the lock date does.
	 */
	@Transactional
	public SettingsResponse update(long businessId, SettingsRequest request) {
		businesses.lockById(businessId).orElseThrow(() -> new NotFoundException("Business", businessId));
		var business = find(businessId);

		var accountId = request.retainedEarningsAccountId();
		if (accountId != null) {
			var account = accounts.findByIdAndBusinessId(accountId, businessId)
				.orElseThrow(() -> new BusinessRuleException("unknown-account", "Account does not exist",
						"Account " + accountId + " does not exist."));
			if (account.getType() != AccountType.EQUITY) {
				throw new BusinessRuleException("retained-earnings-not-equity",
						"Retained Earnings must be an equity account", "Account " + account.getCode() + " is "
								+ account.getType() + "; the Retained Earnings account must be EQUITY.");
			}
		}

		var lockedThrough = request.lockedThrough();
		var today = LocalDate.now(clock);
		if (lockedThrough != null && lockedThrough.isAfter(today)) {
			throw new BusinessRuleException("lock-date-in-future", "Lock date is in the future",
					"The lock date (" + lockedThrough + ") can't be after today (" + today + ").");
		}

		business.setYearEnd(request.fiscalYearEndMonth(), accountId);
		if (!Objects.equals(lockedThrough, business.getLockedThrough())) {
			business.lockThrough(lockedThrough, clock.instant().truncatedTo(ChronoUnit.MICROS), currentUser.id());
		}
		businesses.flush();
		return toResponse(business);
	}

	private Business find(long businessId) {
		return businesses.findById(businessId).orElseThrow(() -> new NotFoundException("Business", businessId));
	}

	private SettingsResponse toResponse(Business b) {
		var accountId = b.getRetainedEarningsAccountId();
		var account = accountId == null ? null
				: accounts.findByIdAndBusinessId(accountId, b.getId())
					.map(a -> new SettingsResponse.AccountRef(a.getId(), a.getCode(), a.getName()))
					.orElse(null);
		var changedById = b.getLockedThroughChangedBy();
		var changedBy = changedById == null ? null
				: new SettingsResponse.UserRef(changedById, users.find(changedById).getDisplayName());
		return new SettingsResponse(b.getFiscalYearEndMonth(), account, b.getLockedThrough(),
				b.getLockedThroughChangedAt(), changedBy,
				FiscalYear.containing(LocalDate.now(clock), b.getFiscalYearEndMonth()));
	}

}
