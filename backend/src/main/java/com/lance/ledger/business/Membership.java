package com.lance.ledger.business;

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
 * Links a user to a business with a role (table {@code business_membership}, V7). Deactivating it removes the user
 * from that business only. Never deleted.
 */
@Entity
@Table(name = "business_membership")
public class Membership {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "business_id", nullable = false, updatable = false)
	private Long businessId;

	@Column(name = "user_id", nullable = false, updatable = false)
	private Long userId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private MembershipRole role;

	@Column(nullable = false)
	private boolean active = true;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected Membership() {
		// for JPA
	}

	Membership(long businessId, long userId, MembershipRole role) {
		this.businessId = businessId;
		this.userId = userId;
		this.role = role;
	}

	void setRole(MembershipRole role) {
		this.role = role;
	}

	void setActive(boolean active) {
		this.active = active;
	}

	public Long getId() {
		return id;
	}

	public Long getBusinessId() {
		return businessId;
	}

	public Long getUserId() {
		return userId;
	}

	public MembershipRole getRole() {
		return role;
	}

	public boolean isActive() {
		return active;
	}

	/** An admin who counts toward A4: an active business-admin membership. */
	boolean isActiveAdmin() {
		return active && role == MembershipRole.BUSINESS_ADMIN;
	}

}
