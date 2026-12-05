package com.lance.ledger.account;

import java.time.Instant;

import org.hibernate.annotations.CreationTimestamp;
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
 * A chart-of-accounts entry (table {@code account}, V2, V6). Belongs to one business for life; codes are unique within
 * it. Never deleted, only deactivated (R7).
 */
@Entity
@Table(name = "account")
public class Account {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "business_id", nullable = false, updatable = false)
	private Long businessId;

	@Column(nullable = false, length = 20)
	private String code;

	@Column(nullable = false, length = 100)
	private String name;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 10)
	private AccountType type;

	@Enumerated(EnumType.STRING)
	@Column(length = 10)
	private AccountSubtype subtype;

	@Column(name = "parent_id")
	private Long parentId;

	@Column(length = 500)
	private String description;

	@Column(nullable = false)
	private boolean active = true;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected Account() {
		// for JPA
	}

	public Account(long businessId, String code, String name, AccountType type, AccountSubtype subtype,
			String description, Long parentId) {
		this.businessId = businessId;
		update(code, name, type, subtype, description, parentId);
	}

	/** Replaces the editable fields. The service checks the rules (locked code/type, valid parent) first. */
	void update(String code, String name, AccountType type, AccountSubtype subtype, String description,
			Long parentId) {
		this.code = code;
		this.name = name;
		this.type = type;
		this.subtype = subtype;
		this.description = description;
		this.parentId = parentId;
	}

	void activate() {
		this.active = true;
	}

	void deactivate() {
		this.active = false;
	}

	public Long getId() {
		return id;
	}

	public Long getBusinessId() {
		return businessId;
	}

	public String getCode() {
		return code;
	}

	public String getName() {
		return name;
	}

	public AccountType getType() {
		return type;
	}

	/** Null for an ordinary account. */
	public AccountSubtype getSubtype() {
		return subtype;
	}

	public Long getParentId() {
		return parentId;
	}

	public String getDescription() {
		return description;
	}

	public boolean isActive() {
		return active;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

}
