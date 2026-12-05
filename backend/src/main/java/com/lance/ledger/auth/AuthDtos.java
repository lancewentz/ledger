package com.lance.ledger.auth;

import java.time.Instant;
import java.util.List;

import com.lance.ledger.business.BusinessStatus;
import com.lance.ledger.business.MembershipRole;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request and response bodies of {@code /auth} (DESIGN.md §7.1). */
public final class AuthDtos {

	private AuthDtos() {
	}

	public record LoginRequest(@NotBlank String email, @NotBlank String password) {
	}

	/** {@code password} follows the same rules as a password change (422 {@code invalid-password}). */
	public record ActivateRequest(@NotBlank String token, @NotBlank @Size(max = 100) String displayName,
			@NotBlank String password) {
	}

	public record LinkCheckRequest(@NotBlank String token) {
	}

	/** What a still-usable email link belongs to, so the page can greet the person and pre-fill their name. */
	public record LinkCheckResponse(String email, String displayName) {
	}

	public record ForgotPasswordRequest(@NotBlank String email) {
	}

	public record ResetPasswordRequest(@NotBlank String token, @NotBlank String password) {
	}

	public record UpdateMeRequest(@NotBlank @Size(max = 100) String displayName) {
	}

	/** {@code newPassword} must be 8–72 characters and at most 72 bytes in UTF-8 (BCrypt's limit); checked as 422. */
	public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank String newPassword) {
	}

	public record UserResponse(Long id, String email, String displayName, boolean systemAdmin) {

		static UserResponse from(AppUser user) {
			return new UserResponse(user.getId(), user.getEmail(), user.getDisplayName(), user.isSystemAdmin());
		}
	}

	/** One business the user is an active member of; suspended ones are listed with their status. */
	public record MyBusiness(Long id, String name, BusinessStatus status, MembershipRole role) {
	}

	public record MeResponse(UserResponse user, List<MyBusiness> businesses) {
	}

	public record LoginResponse(String token, Instant expiresAt, UserResponse user, List<MyBusiness> businesses) {
	}

	public record TokenResponse(String token, Instant expiresAt) {
	}

}
