package com.lance.ledger.auth;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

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
 * A person with one login (table {@code app_user}, V1, V7). The email is stored lower-case. {@code systemAdmin} is
 * fixed at creation: a system admin account never has business memberships (A6).
 */
@Entity
@Table(name = "app_user")
public class AppUser {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 254)
	private String email;

	@Column(name = "password_hash", length = 100)
	private String passwordHash;

	/** The linked Google account's ID token {@code sub} (v1.3, A9), or null. Never matched by email. */
	@Column(name = "google_subject", length = 255)
	private String googleSubject;

	@Column(name = "display_name", nullable = false, length = 100)
	private String displayName;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 12)
	private UserStatus status;

	@Column(name = "system_admin", nullable = false, updatable = false)
	private boolean systemAdmin;

	/** A7: tokens carry this value (as epoch milliseconds); changing it invalidates every earlier token. */
	@Column(name = "credentials_changed_at", nullable = false)
	private Instant credentialsChangedAt;

	/**
	 * Time of the last successful login (V12), or null if never. Written only by
	 * {@link AppUserRepository#recordLogin}, so saving the entity never touches it (and never bumps {@code updatedAt}).
	 */
	@Column(name = "last_login_at", insertable = false, updatable = false)
	private Instant lastLoginAt;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected AppUser() {
		// for JPA
	}

	/** A new invited user with no password yet. */
	static AppUser invited(String email, String displayName, boolean systemAdmin, Instant now) {
		var user = new AppUser();
		user.email = email;
		user.displayName = displayName;
		user.systemAdmin = systemAdmin;
		user.status = UserStatus.INVITED;
		user.credentialsChangedAt = now.truncatedTo(ChronoUnit.MILLIS);
		return user;
	}

	/** Sets a new password hash and invalidates every token issued before (A7). */
	void changePassword(String passwordHash, Instant now) {
		this.passwordHash = passwordHash;
		this.credentialsChangedAt = now.truncatedTo(ChronoUnit.MILLIS);
	}

	/** An invited user accepts: sets name and password and becomes ACTIVE (Phase 5c, {@code /auth/activate}). */
	void activate(String displayName, String passwordHash, Instant now) {
		this.displayName = displayName;
		this.status = UserStatus.ACTIVE;
		changePassword(passwordHash, now);
	}

	/** An invited user accepts with Google instead of a password (v1.3): links the account and becomes ACTIVE. */
	void activateWithGoogle(String displayName, String googleSubject, Instant now) {
		this.displayName = displayName;
		this.googleSubject = googleSubject;
		this.status = UserStatus.ACTIVE;
		this.credentialsChangedAt = now.truncatedTo(ChronoUnit.MILLIS);
	}

	void linkGoogle(String googleSubject) {
		this.googleSubject = googleSubject;
	}

	/** Unlinks Google and invalidates every token issued before (A11). */
	void unlinkGoogle(Instant now) {
		this.googleSubject = null;
		this.credentialsChangedAt = now.truncatedTo(ChronoUnit.MILLIS);
	}

	void rename(String displayName) {
		this.displayName = displayName;
	}

	void deactivate() {
		this.status = UserStatus.DEACTIVATED;
	}

	/** Back to ACTIVE, or to INVITED if the user has no way to sign in (no password, no Google account). */
	void reactivate() {
		this.status = hasPassword() || isGoogleConnected() ? UserStatus.ACTIVE : UserStatus.INVITED;
	}

	public boolean hasPassword() {
		return passwordHash != null;
	}

	public boolean isGoogleConnected() {
		return googleSubject != null;
	}

	public Long getId() {
		return id;
	}

	public String getEmail() {
		return email;
	}

	String getPasswordHash() {
		return passwordHash;
	}

	public String getDisplayName() {
		return displayName;
	}

	public UserStatus getStatus() {
		return status;
	}

	public boolean isSystemAdmin() {
		return systemAdmin;
	}

	public Instant getCredentialsChangedAt() {
		return credentialsChangedAt;
	}

	public Instant getLastLoginAt() {
		return lastLoginAt;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

}
