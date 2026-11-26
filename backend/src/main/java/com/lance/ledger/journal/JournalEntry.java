package com.lance.ledger.journal;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.hibernate.annotations.Generated;
import org.hibernate.annotations.Immutable;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

/**
 * A posted journal entry (table {@code journal_entry}, V3). Immutable once inserted (R5): Hibernate never issues an
 * UPDATE for it, and the V4 triggers reject one anyway. It belongs to one business; the database assigns
 * {@code entryNumber} from that business's counter on insert (R9, V6).
 */
@Entity
@Immutable
@Table(name = "journal_entry")
public class JournalEntry {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "business_id", nullable = false)
	private Long businessId;

	@Generated
	@Column(name = "entry_number", nullable = false)
	private Long entryNumber;

	@Column(name = "entry_date", nullable = false)
	private LocalDate entryDate;

	@Column(nullable = false, length = 500)
	private String description;

	@Column(length = 100)
	private String reference;

	@Column(name = "reverses_entry_id", unique = true)
	private Long reversesEntryId;

	@Column(name = "created_by", nullable = false)
	private Long createdBy;

	@Generated
	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@OneToMany(mappedBy = "entry", cascade = CascadeType.PERSIST)
	@OrderBy("lineNumber")
	private List<JournalLine> lines = new ArrayList<>();

	protected JournalEntry() {
		// for JPA
	}

	JournalEntry(long businessId, LocalDate entryDate, String description, String reference, Long reversesEntryId,
			long createdBy) {
		this.businessId = businessId;
		this.entryDate = entryDate;
		this.description = description;
		this.reference = reference;
		this.reversesEntryId = reversesEntryId;
		this.createdBy = createdBy;
	}

	/** Adds the next line, numbered from 1. Only before the entry is persisted. */
	void addLine(long accountId, BigDecimal debit, BigDecimal credit, String memo) {
		lines.add(new JournalLine(this, (short) (lines.size() + 1), accountId, debit, credit, memo));
	}

	/** Sum of the debit side, which equals the credit side for any entry that could be posted (R4). */
	public BigDecimal total() {
		return lines.stream().map(JournalLine::getDebit).reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	public Long getId() {
		return id;
	}

	public Long getBusinessId() {
		return businessId;
	}

	public Long getEntryNumber() {
		return entryNumber;
	}

	public LocalDate getEntryDate() {
		return entryDate;
	}

	public String getDescription() {
		return description;
	}

	public String getReference() {
		return reference;
	}

	public Long getReversesEntryId() {
		return reversesEntryId;
	}

	public Long getCreatedBy() {
		return createdBy;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public List<JournalLine> getLines() {
		return Collections.unmodifiableList(lines);
	}

}
