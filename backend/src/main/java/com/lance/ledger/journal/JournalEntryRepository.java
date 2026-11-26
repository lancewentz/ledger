package com.lance.ledger.journal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Lookups take the business id (DESIGN.md §2 rule 9); row-level security filters the same way underneath. Use these
 * methods, not the inherited {@code findById}.
 */
public interface JournalEntryRepository extends JpaRepository<JournalEntry, Long> {

	/** Total of the debit side of one entry, for list rows. */
	interface EntryTotal {
		Long getEntryId();

		BigDecimal getTotal();
	}

	@EntityGraph(attributePaths = "lines")
	Optional<JournalEntry> findWithLinesByIdAndBusinessId(Long id, Long businessId);

	/** The entry that reverses {@code id}, if any (R8 allows at most one). */
	@Query("select e.id from JournalEntry e where e.reversesEntryId = :id")
	Optional<Long> findReversalIdOf(@Param("id") Long id);

	/**
	 * Filtered list of one business's entries. Null {@code from}, {@code to} or {@code accountId} means "any". {@code pattern} is a lower-case
	 * LIKE pattern with {@code !} as the escape character, matched against description and reference.
	 */
	@Query("""
			select e from JournalEntry e
			where e.businessId = :businessId
			  and (cast(:from as LocalDate) is null or e.entryDate >= :from)
			  and (cast(:to as LocalDate) is null or e.entryDate <= :to)
			  and (:accountId is null or exists (
			        select 1 from JournalLine l where l.entry = e and l.accountId = :accountId))
			  and (lower(e.description) like :pattern escape '!'
			       or lower(coalesce(e.reference, '')) like :pattern escape '!')
			""")
	Page<JournalEntry> search(@Param("businessId") long businessId, @Param("from") LocalDate from, @Param("to") LocalDate to,
			@Param("accountId") Long accountId, @Param("pattern") String pattern, Pageable pageable);

	@Query("""
			select l.entry.id as entryId, sum(l.debit) as total from JournalLine l
			where l.entry.id in :ids group by l.entry.id
			""")
	List<EntryTotal> totals(@Param("ids") Collection<Long> ids);

	/**
	 * Runs the deferred V4 balance checks (R1, R4) now instead of at commit. A violation then surfaces as a
	 * {@code DataIntegrityViolationException} from this call, inside the request, rather than as an untranslated
	 * failure during commit. Call after flushing the entry and its lines.
	 */
	@Modifying
	@Query(value = "SET CONSTRAINTS journal_entry_balanced, journal_line_balanced IMMEDIATE", nativeQuery = true)
	void checkBalanceConstraintsNow();

}
