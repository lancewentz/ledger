package com.lance.ledger.journal;

import java.math.BigDecimal;

import org.hibernate.annotations.Immutable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * One debit or credit line of a {@link JournalEntry} (table {@code journal_line}, V3). Immutable (R5). Carries its
 * entry's business so the database can check that the entry and the account are in that business too (R10).
 */
@Entity
@Immutable
@Table(name = "journal_line")
public class JournalLine {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "entry_id", nullable = false)
	private JournalEntry entry;

	@Column(name = "business_id", nullable = false)
	private Long businessId;

	@Column(name = "line_number", nullable = false)
	private short lineNumber;

	@Column(name = "account_id", nullable = false)
	private Long accountId;

	@Column(nullable = false)
	private BigDecimal debit;

	@Column(nullable = false)
	private BigDecimal credit;

	@Column(length = 255)
	private String memo;

	protected JournalLine() {
		// for JPA
	}

	JournalLine(JournalEntry entry, short lineNumber, long accountId, BigDecimal debit, BigDecimal credit,
			String memo) {
		this.entry = entry;
		this.businessId = entry.getBusinessId();
		this.lineNumber = lineNumber;
		this.accountId = accountId;
		this.debit = debit;
		this.credit = credit;
		this.memo = memo;
	}

	public Long getId() {
		return id;
	}

	public Long getBusinessId() {
		return businessId;
	}

	public short getLineNumber() {
		return lineNumber;
	}

	public Long getAccountId() {
		return accountId;
	}

	public BigDecimal getDebit() {
		return debit;
	}

	public BigDecimal getCredit() {
		return credit;
	}

	public String getMemo() {
		return memo;
	}

}
