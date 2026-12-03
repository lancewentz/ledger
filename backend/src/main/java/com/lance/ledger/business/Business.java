package com.lance.ledger.business;

import java.time.Instant;
import java.time.LocalDate;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.UpdateTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A set of books (table {@code business}, V6, V9). {@code next_entry_number} is deliberately not mapped: only the
 * database trigger that numbers journal entries (R9) reads and writes it, so an update here can never overwrite it.
 * {@code @DynamicUpdate} writes only the columns that changed, so a system admin renaming the business and a business
 * admin changing its year-end settings at the same time don't overwrite each other.
 */
@Entity
@Table(name = "business")
@DynamicUpdate
public class Business {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 100)
	private String name;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 10)
	private BusinessStatus status = BusinessStatus.ACTIVE;

	/** 1-12; the fiscal year ends on the last day of this month (DESIGN.md §5.5). */
	@Column(name = "fiscal_year_end_month", nullable = false)
	private short fiscalYearEndMonth = 12;

	@Column(name = "retained_earnings_account_id")
	private Long retainedEarningsAccountId;

	/** R11: entries dated on or before this are rejected. Null means nothing is locked. */
	@Column(name = "locked_through")
	private LocalDate lockedThrough;

	@Column(name = "locked_through_changed_at")
	private Instant lockedThroughChangedAt;

	@Column(name = "locked_through_changed_by")
	private Long lockedThroughChangedBy;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected Business() {
		// for JPA
	}

	public Business(String name) {
		this.name = name;
	}

	void rename(String name) {
		this.name = name;
	}

	void setStatus(BusinessStatus status) {
		this.status = status;
	}

	void setYearEnd(int fiscalYearEndMonth, Long retainedEarningsAccountId) {
		this.fiscalYearEndMonth = (short) fiscalYearEndMonth;
		this.retainedEarningsAccountId = retainedEarningsAccountId;
	}

	/** Sets the lock date and records who changed it and when. */
	void lockThrough(LocalDate lockedThrough, Instant changedAt, long changedBy) {
		this.lockedThrough = lockedThrough;
		this.lockedThroughChangedAt = changedAt;
		this.lockedThroughChangedBy = changedBy;
	}

	public Long getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public BusinessStatus getStatus() {
		return status;
	}

	public int getFiscalYearEndMonth() {
		return fiscalYearEndMonth;
	}

	public Long getRetainedEarningsAccountId() {
		return retainedEarningsAccountId;
	}

	public LocalDate getLockedThrough() {
		return lockedThrough;
	}

	public Instant getLockedThroughChangedAt() {
		return lockedThroughChangedAt;
	}

	public Long getLockedThroughChangedBy() {
		return lockedThroughChangedBy;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

}
