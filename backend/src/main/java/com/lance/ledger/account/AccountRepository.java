package com.lance.ledger.account;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Every lookup takes the business id (DESIGN.md §2 rule 9). Row-level security filters the same way underneath, so a
 * forgotten filter would return nothing rather than another business's accounts. Use these methods, not the inherited
 * {@code findById}/{@code findAllById}.
 */
public interface AccountRepository extends JpaRepository<Account, Long> {

	/** Sums of all posted debits and credits for one account. */
	interface PostingTotals {
		BigDecimal getDebits();

		BigDecimal getCredits();
	}

	Optional<Account> findByIdAndBusinessId(Long id, Long businessId);

	List<Account> findAllByBusinessIdAndIdIn(Long businessId, Collection<Long> ids);

	/** True when the business has any account, active or not. */
	boolean existsByBusinessId(Long businessId);

	boolean existsByBusinessIdAndCode(Long businessId, String code);

	boolean existsByBusinessIdAndCodeAndIdNot(Long businessId, String code, Long id);

	boolean existsByBusinessIdAndParentIdAndTypeNot(Long businessId, Long parentId, AccountType type);

	/**
	 * Filtered list of one business's accounts. A null {@code type} or {@code active} means "any". {@code pattern} is
	 * a lower-case LIKE pattern with {@code !} as the escape character, matched against code and name.
	 */
	@Query("""
			select a from Account a
			where a.businessId = :businessId
			  and (:type is null or a.type = :type)
			  and (:active is null or a.active = :active)
			  and (lower(a.code) like :pattern escape '!' or lower(a.name) like :pattern escape '!')
			""")
	Page<Account> search(@Param("businessId") long businessId, @Param("type") AccountType type,
			@Param("active") Boolean active, @Param("pattern") String pattern, Pageable pageable);

	@Query(value = """
			SELECT EXISTS (SELECT 1 FROM journal_line WHERE business_id = :businessId AND account_id = :accountId)
			""", nativeQuery = true)
	boolean hasPostings(@Param("businessId") long businessId, @Param("accountId") long accountId);

	@Query(value = """
			SELECT COALESCE(SUM(debit), 0.00) AS debits, COALESCE(SUM(credit), 0.00) AS credits
			FROM journal_line WHERE business_id = :businessId AND account_id = :accountId
			""", nativeQuery = true)
	PostingTotals postingTotals(@Param("businessId") long businessId, @Param("accountId") long accountId);

}
