package com.lance.ledger.account;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.business.BusinessRepository;
import com.lance.ledger.common.ConflictException;
import com.lance.ledger.common.NotFoundException;

/**
 * Adds the {@link StarterChart} to a business that has no accounts yet (DESIGN.md §5.6), and makes its 3900 the
 * business's Retained Earnings account.
 * <p>
 * Row-level security only lets the transaction insert accounts for the business in scope ({@code app.business_id}), so
 * callers run this with {@code businessId} in scope: a {@code /businesses/{businessId}} request, or onboarding, which
 * puts the new business in scope for its own transaction.
 */
@Service
public class StarterChartService {

	private final AccountRepository accounts;
	private final BusinessRepository businesses;

	public StarterChartService(AccountRepository accounts, BusinessRepository businesses) {
		this.accounts = accounts;
		this.businesses = businesses;
	}

	/**
	 * Adds the starter chart, or throws 409 {@code accounts-exist} if the business has any account, active or not. The
	 * business row is locked before the check, so two requests at once add the chart only once.
	 */
	@Transactional
	public List<AccountSummary> addTo(long businessId) {
		businesses.lockById(businessId).orElseThrow(() -> new NotFoundException("Business", businessId));
		if (accounts.existsByBusinessId(businessId)) {
			throw new ConflictException("accounts-exist", "The business already has accounts",
					"The standard accounts can only be added while the business has no accounts.");
		}
		var created = accounts.saveAllAndFlush(StarterChart.ACCOUNTS.stream()
			.map(e -> new Account(businessId, e.code(), e.name(), e.type(), e.subtype(), null, null))
			.toList());
		var retainedEarnings = created.stream()
			.filter(a -> a.getCode().equals(StarterChart.RETAINED_EARNINGS_CODE))
			.findFirst()
			.orElseThrow();
		businesses.setRetainedEarningsAccount(businessId, retainedEarnings.getId());
		return created.stream().map(AccountSummary::from).toList();
	}

}
