package com.lance.ledger.account;

import java.util.HashSet;
import java.util.Objects;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.business.BusinessRepository;
import com.lance.ledger.business.CurrentBusiness;
import com.lance.ledger.common.BusinessRuleException;
import com.lance.ledger.common.ConflictException;
import com.lance.ledger.common.Money;
import com.lance.ledger.common.NotFoundException;
import com.lance.ledger.common.Search;

/**
 * Chart-of-accounts rules (DESIGN.md §7.2), always within the current business:
 * <ul>
 * <li>codes are unique within the business (409);</li>
 * <li>{@code code} and {@code type} are locked once the account has postings (422);</li>
 * <li>a parent must exist in the same business, have the same type, and not create a cycle (422);</li>
 * <li>the business's Retained Earnings account stays EQUITY (422 {@code retained-earnings-not-equity}, §5.5);</li>
 * <li>a subtype fits the account type: CASH for ASSET, DRAWS for EQUITY (422 {@code invalid-subtype});</li>
 * <li>there is no delete, only deactivate (R7).</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class AccountService {

	private final AccountRepository accounts;
	private final BusinessRepository businesses;
	private final CurrentBusiness currentBusiness;

	public AccountService(AccountRepository accounts, BusinessRepository businesses, CurrentBusiness currentBusiness) {
		this.accounts = accounts;
		this.businesses = businesses;
		this.currentBusiness = currentBusiness;
	}

	public Page<AccountSummary> list(AccountType type, Boolean active, String q, Pageable pageable) {
		return accounts.search(currentBusiness.id(), type, active, Search.likePattern(q), pageable)
			.map(AccountSummary::from);
	}

	public AccountResponse get(long id) {
		return toResponse(find(id));
	}

	@Transactional
	public AccountResponse create(AccountRequest request) {
		var req = request.normalized();
		var businessId = currentBusiness.id();
		if (accounts.existsByBusinessIdAndCode(businessId, req.code())) {
			throw duplicateCode(req.code());
		}
		checkSubtype(req);
		checkParent(null, req.type(), req.parentId());
		var saved = accounts.saveAndFlush(new Account(businessId, req.code(), req.name(), req.type(), req.subtype(),
				req.description(), req.parentId()));
		return toResponse(saved);
	}

	@Transactional
	public AccountResponse update(long id, AccountRequest request) {
		var req = request.normalized();
		var account = find(id);

		boolean codeChanged = !account.getCode().equals(req.code());
		boolean typeChanged = account.getType() != req.type();
		var businessId = account.getBusinessId();
		if ((codeChanged || typeChanged) && accounts.hasPostings(businessId, id)) {
			throw new BusinessRuleException("account-locked", "Account code and type are locked",
					"Account " + account.getCode() + " has postings, so its code and type cannot change.");
		}
		if (typeChanged && req.type() != AccountType.EQUITY
				&& businesses.existsByIdAndRetainedEarningsAccountId(businessId, id)) {
			throw new BusinessRuleException("retained-earnings-not-equity",
					"Retained Earnings must be an equity account", "Account " + account.getCode()
							+ " is this business's Retained Earnings account, so it must stay EQUITY. Choose another "
							+ "Retained Earnings account in Settings first.");
		}
		if (codeChanged && accounts.existsByBusinessIdAndCodeAndIdNot(businessId, req.code(), id)) {
			throw duplicateCode(req.code());
		}
		if (typeChanged && accounts.existsByBusinessIdAndParentIdAndTypeNot(businessId, id, req.type())) {
			throw new BusinessRuleException("invalid-parent", "Invalid parent account",
					"Account " + account.getCode() + " has child accounts of type " + account.getType()
							+ "; a parent and its children must have the same type.");
		}
		checkSubtype(req);
		checkParent(id, req.type(), req.parentId());

		account.update(req.code(), req.name(), req.type(), req.subtype(), req.description(), req.parentId());
		accounts.flush();
		return toResponse(account);
	}

	@Transactional
	public AccountResponse deactivate(long id) {
		var account = find(id);
		account.deactivate();
		accounts.flush();
		return toResponse(account);
	}

	@Transactional
	public AccountResponse activate(long id) {
		var account = find(id);
		account.activate();
		accounts.flush();
		return toResponse(account);
	}

	private Account find(long id) {
		return accounts.findByIdAndBusinessId(id, currentBusiness.id())
			.orElseThrow(() -> new NotFoundException("Account", id));
	}

	/** A subtype fits one account type only (DB constraint {@code account_subtype_matches_type}). */
	private static void checkSubtype(AccountRequest req) {
		if (req.subtype() != null && req.subtype().type() != req.type()) {
			throw new BusinessRuleException("invalid-subtype", "Subtype doesn't fit the account type",
					"Subtype " + req.subtype() + " is only for " + req.subtype().type() + " accounts, but this account is "
							+ req.type() + ".");
		}
	}

	/** {@code selfId} is null when creating. */
	private void checkParent(Long selfId, AccountType type, Long parentId) {
		if (parentId == null) {
			return;
		}
		if (Objects.equals(selfId, parentId)) {
			throw cycle();
		}
		var businessId = currentBusiness.id();
		var parent = accounts.findByIdAndBusinessId(parentId, businessId)
			.orElseThrow(() -> new BusinessRuleException("invalid-parent", "Invalid parent account",
					"Parent account " + parentId + " does not exist."));
		if (parent.getType() != type) {
			throw new BusinessRuleException("invalid-parent", "Invalid parent account",
					"Parent account " + parent.getCode() + " is " + parent.getType() + ", but this account is " + type
							+ "; a parent and its children must have the same type.");
		}
		if (selfId != null) {
			// Walk up from the new parent; reaching this account means the change would create a cycle.
			var seen = new HashSet<Long>();
			for (Long ancestor = parent.getParentId(); ancestor != null && seen.add(ancestor);
					ancestor = accounts.findByIdAndBusinessId(ancestor, businessId).map(Account::getParentId).orElse(null)) {
				if (ancestor.equals(selfId)) {
					throw cycle();
				}
			}
		}
	}

	private AccountResponse toResponse(Account a) {
		var totals = accounts.postingTotals(a.getBusinessId(), a.getId());
		var balance = a.getType().balance(totals.getDebits(), totals.getCredits());
		return new AccountResponse(a.getId(), a.getCode(), a.getName(), a.getType(), a.getSubtype(), a.getParentId(),
				a.getDescription(), a.isActive(), accounts.hasPostings(a.getBusinessId(), a.getId()), Money.format(balance),
				a.getCreatedAt(), a.getUpdatedAt());
	}

	private static ConflictException duplicateCode(String code) {
		return new ConflictException("duplicate-account-code", "Account code already exists",
				"An account with code " + code + " already exists.");
	}

	private static BusinessRuleException cycle() {
		return new BusinessRuleException("invalid-parent", "Invalid parent account",
				"An account cannot be its own parent or ancestor.");
	}

}
