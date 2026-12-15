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

	/** {@code hasPassword} and {@code googleConnected} are the user's sign-in methods (v1.3). */
	public record UserResponse(Long id, String email, String displayName, boolean systemAdmin, boolean hasPassword,
			boolean googleConnected) {

		static UserResponse from(AppUser user) {
			return new UserResponse(user.getId(), user.getEmail(), user.getDisplayName(), user.isSystemAdmin(),
					user.hasPassword(), user.isGoogleConnected());
		}
	}

	// --- Google sign-in (v1.3, DESIGN.md §5.4) -------------------------------------------------------------------------

	/** {@code google} is null when Google sign-in is not configured. */
	public record ProvidersResponse(GoogleProvider google) {
	}

	/** What the front end needs to send the browser to Google. {@code redirectUri} must be used as is. */
	public record GoogleProvider(String clientId, String authorizationUri, String redirectUri) {
	}

	/** What the callback page got back from Google, plus the PKCE verifier and nonce it created. */
	public record GoogleLoginRequest(@NotBlank @Size(max = MAX_GOOGLE_VALUE) String code,
			@NotBlank @Size(max = MAX_GOOGLE_VALUE) String codeVerifier,
			@NotBlank @Size(max = MAX_GOOGLE_VALUE) String nonce) {
	}

	public record GoogleActivateRequest(@NotBlank String token, @NotBlank @Size(max = 100) String displayName,
			@NotBlank @Size(max = MAX_GOOGLE_VALUE) String code,
			@NotBlank @Size(max = MAX_GOOGLE_VALUE) String codeVerifier,
			@NotBlank @Size(max = MAX_GOOGLE_VALUE) String nonce) {
	}

	public record GoogleConnectRequest(@NotBlank @Size(max = MAX_GOOGLE_VALUE) String code,
			@NotBlank @Size(max = MAX_GOOGLE_VALUE) String codeVerifier,
			@NotBlank @Size(max = MAX_GOOGLE_VALUE) String nonce, @NotBlank String currentPassword) {
	}

	public record GoogleDisconnectRequest(@NotBlank String currentPassword) {
	}

	/** Generous upper bound on a code, verifier or nonce, so nobody can post megabytes. */
	static final int MAX_GOOGLE_VALUE = 2048;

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
