package com.lance.ledger.account;

import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.common.BusinessRuleException;
import com.lance.ledger.common.ConflictException;
import com.lance.ledger.common.Money;
import com.lance.ledger.common.NotFoundException;

/**
 * Chart-of-accounts rules (DESIGN.md §7.2):
 * <ul>
 * <li>codes are unique (409);</li>
 * <li>{@code code} and {@code type} are locked once the account has postings (422);</li>
 * <li>a parent must exist, have the same type, and not create a cycle (422);</li>
 * <li>there is no delete, only deactivate (R7).</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class AccountService {

	private final AccountRepository accounts;

	public AccountService(AccountRepository accounts) {
		this.accounts = accounts;
	}

	public Page<AccountSummary> list(AccountType type, Boolean active, String q, Pageable pageable) {
		return accounts.search(type, active, likePattern(q), pageable).map(AccountSummary::from);
	}

	public AccountResponse get(long id) {
		return toResponse(find(id));
	}

	@Transactional
	public AccountResponse create(AccountRequest request) {
		var req = request.normalized();
		if (accounts.existsByCode(req.code())) {
			throw duplicateCode(req.code());
		}
		checkParent(null, req.type(), req.parentId());
		var saved = accounts.saveAndFlush(
				new Account(req.code(), req.name(), req.type(), req.description(), req.parentId()));
		return toResponse(saved);
	}

	@Transactional
	public AccountResponse update(long id, AccountRequest request) {
		var req = request.normalized();
		var account = find(id);

		boolean codeChanged = !account.getCode().equals(req.code());
		boolean typeChanged = account.getType() != req.type();
		if ((codeChanged || typeChanged) && accounts.hasPostings(id)) {
			throw new BusinessRuleException("account-locked", "Account code and type are locked",
					"Account " + account.getCode() + " has postings, so its code and type cannot change.");
		}
		if (codeChanged && accounts.existsByCodeAndIdNot(req.code(), id)) {
			throw duplicateCode(req.code());
		}
		if (typeChanged && accounts.existsByParentIdAndTypeNot(id, req.type())) {
			throw new BusinessRuleException("invalid-parent", "Invalid parent account",
					"Account " + account.getCode() + " has child accounts of type " + account.getType()
							+ "; a parent and its children must have the same type.");
		}
		checkParent(id, req.type(), req.parentId());

		account.update(req.code(), req.name(), req.type(), req.description(), req.parentId());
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
		return accounts.findById(id).orElseThrow(() -> new NotFoundException("Account", id));
	}

	/** {@code selfId} is null when creating. */
	private void checkParent(Long selfId, AccountType type, Long parentId) {
		if (parentId == null) {
			return;
		}
		if (Objects.equals(selfId, parentId)) {
			throw cycle();
		}
		var parent = accounts.findById(parentId)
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
					ancestor = accounts.findById(ancestor).map(Account::getParentId).orElse(null)) {
				if (ancestor.equals(selfId)) {
					throw cycle();
				}
			}
		}
	}

	private AccountResponse toResponse(Account a) {
		var totals = accounts.postingTotals(a.getId());
		var balance = a.getType().balance(totals.getDebits(), totals.getCredits());
		return new AccountResponse(a.getId(), a.getCode(), a.getName(), a.getType(), a.getParentId(),
				a.getDescription(), a.isActive(), accounts.hasPostings(a.getId()), Money.format(balance),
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

	/** Lower-case, LIKE-escaped (escape character {@code !}) contains-pattern; matches everything when q is blank. */
	static String likePattern(String q) {
		if (q == null || q.isBlank()) {
			return "%";
		}
		var escaped = q.strip().toLowerCase(Locale.ROOT)
			.replace("!", "!!")
			.replace("%", "!%")
			.replace("_", "!_");
		return "%" + escaped + "%";
	}

}
