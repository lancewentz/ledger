package com.lance.ledger.account;

import java.math.BigDecimal;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountRepository extends JpaRepository<Account, Long> {

	/** Sums of all posted debits and credits for one account. */
	interface PostingTotals {
		BigDecimal getDebits();

		BigDecimal getCredits();
	}

	boolean existsByCode(String code);

	boolean existsByCodeAndIdNot(String code, Long id);

	boolean existsByParentIdAndTypeNot(Long parentId, AccountType type);

	/**
	 * Filtered list. A null {@code type} or {@code active} means "any". {@code pattern} is a lower-case LIKE pattern
	 * with {@code !} as the escape character, matched against code and name.
	 */
	@Query("""
			select a from Account a
			where (:type is null or a.type = :type)
			  and (:active is null or a.active = :active)
			  and (lower(a.code) like :pattern escape '!' or lower(a.name) like :pattern escape '!')
			""")
	Page<Account> search(@Param("type") AccountType type, @Param("active") Boolean active,
			@Param("pattern") String pattern, Pageable pageable);

	@Query(value = "SELECT EXISTS (SELECT 1 FROM journal_line WHERE account_id = :accountId)", nativeQuery = true)
	boolean hasPostings(@Param("accountId") long accountId);

	@Query(value = """
			SELECT COALESCE(SUM(debit), 0.00) AS debits, COALESCE(SUM(credit), 0.00) AS credits
			FROM journal_line WHERE account_id = :accountId
			""", nativeQuery = true)
	PostingTotals postingTotals(@Param("accountId") long accountId);

}
