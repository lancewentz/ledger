package com.lance.ledger.business;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** The {@code business} table has no row-level security: system-admin and access-check code read it across businesses. */
public interface BusinessRepository extends JpaRepository<Business, Long> {

	/**
	 * Filtered list. A null {@code status} means "any". {@code pattern} is a lower-case LIKE pattern with {@code !} as
	 * the escape character, matched against the name.
	 */
	@Query("""
			select b from Business b
			where (:status is null or b.status = :status)
			  and lower(b.name) like :pattern escape '!'
			""")
	Page<Business> search(@Param("status") BusinessStatus status, @Param("pattern") String pattern, Pageable pageable);

	/** True when {@code accountId} is the business's Retained Earnings account (DESIGN.md §5.5). */
	boolean existsByIdAndRetainedEarningsAccountId(long id, long accountId);

	/**
	 * Sets the Retained Earnings account, for the starter chart (DESIGN.md §5.6). Writes only that column, like the
	 * {@code @DynamicUpdate} entity, and leaves any loaded {@link Business} as it is.
	 */
	@Modifying(flushAutomatically = true)
	@Query("update Business b set b.retainedEarningsAccountId = :accountId where b.id = :id")
	int setRetainedEarningsAccount(@Param("id") long id, @Param("accountId") long accountId);

	/** Locks the business row until the transaction ends (A4, see {@link LastAdminGuard}). */
	@Query(value = "SELECT id FROM business WHERE id = :id FOR UPDATE", nativeQuery = true)
	Optional<Long> lockById(@Param("id") long id);

}
