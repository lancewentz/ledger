package com.lance.ledger.auth;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.lance.ledger.auth.AuthDtos.ActivateRequest;
import com.lance.ledger.auth.AuthDtos.ChangePasswordRequest;
import com.lance.ledger.auth.AuthDtos.ForgotPasswordRequest;
import com.lance.ledger.auth.AuthDtos.GoogleActivateRequest;
import com.lance.ledger.auth.AuthDtos.GoogleConnectRequest;
import com.lance.ledger.auth.AuthDtos.GoogleDisconnectRequest;
import com.lance.ledger.auth.AuthDtos.GoogleLoginRequest;
import com.lance.ledger.auth.AuthDtos.LinkCheckRequest;
import com.lance.ledger.auth.AuthDtos.LinkCheckResponse;
import com.lance.ledger.auth.AuthDtos.LoginRequest;
import com.lance.ledger.auth.AuthDtos.LoginResponse;
import com.lance.ledger.auth.AuthDtos.MeResponse;
import com.lance.ledger.auth.AuthDtos.ProvidersResponse;
import com.lance.ledger.auth.AuthDtos.ResetPasswordRequest;
import com.lance.ledger.auth.AuthDtos.TokenResponse;
import com.lance.ledger.auth.AuthDtos.UpdateMeRequest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Login, the current user, activation, password reset and Google sign-in (DESIGN.md §7.1). */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Auth")
public class AuthController {

	private final AuthService service;

	public AuthController(AuthService service) {
		this.service = service;
	}

	@PostMapping("/login")
	@SecurityRequirements // public
	@Operation(summary = "Log in", description = "Any failure is the same 401.")
	public LoginResponse login(@Valid @RequestBody LoginRequest request) {
		return service.login(request.email(), request.password());
	}

	@PostMapping("/activate")
	@SecurityRequirements // public
	@Operation(summary = "Activate an invited account",
			description = "With the token from the invitation email: sets the name and password and logs in. An "
					+ "invalid, expired or used token is 422 invalid-token.")
	public LoginResponse activate(@Valid @RequestBody ActivateRequest request) {
		return service.activate(request.token(), request.displayName(), request.password());
	}

	@PostMapping("/activate/check")
	@SecurityRequirements // public
	@Operation(summary = "Check an invitation link without using it",
			description = "The invited email and the name the inviter entered, to pre-fill the activation form. An "
					+ "invalid, expired or used token is 422 invalid-token. POST so the token stays out of URLs and "
					+ "access logs.")
	public LinkCheckResponse checkInvitation(@Valid @RequestBody LinkCheckRequest request) {
		return service.checkInvitation(request.token());
	}

	@PostMapping("/forgot-password")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@SecurityRequirements // public
	@Operation(summary = "Ask for a password reset link",
			description = "Always 202 with no body, whether or not the account exists.")
	public void forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
		service.forgotPassword(request.email());
	}

	@PostMapping("/reset-password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@SecurityRequirements // public
	@Operation(summary = "Set a new password from a reset link",
			description = "Every earlier login token stops working. Bad token is 422 invalid-token.")
	public void resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
		service.resetPassword(request.token(), request.password());
	}

	@PostMapping("/reset-password/check")
	@SecurityRequirements // public
	@Operation(summary = "Check a password reset link without using it",
			description = "The account's email and name. A bad token is 422 invalid-token.")
	public LinkCheckResponse checkReset(@Valid @RequestBody LinkCheckRequest request) {
		return service.checkReset(request.token());
	}

	// --- Google sign-in (v1.3, DESIGN.md §5.4) -------------------------------------------------------------------------

	@GetMapping("/providers")
	@SecurityRequirements // public
	@Operation(summary = "Sign-in methods offered besides a password",
			description = "{google: {clientId, authorizationUri, redirectUri}}, or {google: null} when Google sign-in "
					+ "is not configured.")
	public ProvidersResponse providers() {
		return service.providers();
	}

	@PostMapping("/google/login")
	@SecurityRequirements // public
	@Operation(summary = "Sign in with Google",
			description = "With the code Google returned to the callback page, and the PKCE verifier and nonce the page "
					+ "created. 401 google-not-linked if no user has connected this Google account, "
					+ "google-sign-in-failed if Google's answer doesn't check out. 404 google-disabled when off.")
	public LoginResponse googleLogin(@Valid @RequestBody GoogleLoginRequest request) {
		return service.loginWithGoogle(request.code(), request.codeVerifier(), request.nonce());
	}

	@PostMapping("/activate/google")
	@SecurityRequirements // public
	@Operation(summary = "Accept an invitation with Google instead of a password",
			description = "Links the Google account and logs in. 422 invalid-token for a bad invitation link, 409 "
					+ "google-already-linked if that Google account belongs to another user.")
	public LoginResponse activateWithGoogle(@Valid @RequestBody GoogleActivateRequest request) {
		return service.activateWithGoogle(request.token(), request.displayName(), request.code(),
				request.codeVerifier(), request.nonce());
	}

	@PostMapping("/google/connect")
	@Operation(summary = "Connect a Google account to the current user",
			description = "Needs the current password (422 wrong-password). 409 google-already-linked.")
	public MeResponse connectGoogle(@Valid @RequestBody GoogleConnectRequest request) {
		return service.connectGoogle(AuthenticatedUser.current().id(), request.code(), request.codeVerifier(),
				request.nonce(), request.currentPassword());
	}

	@PostMapping("/google/disconnect")
	@Operation(summary = "Disconnect Google from the current user",
			description = "Needs the current password. Returns a new token; every earlier token stops working. 422 "
					+ "last-sign-in-method if the user has no password.")
	public TokenResponse disconnectGoogle(@Valid @RequestBody GoogleDisconnectRequest request) {
		return service.disconnectGoogle(AuthenticatedUser.current().id(), request.currentPassword());
	}

	@GetMapping("/me")
	@Operation(summary = "The current user and their businesses")
	public MeResponse me() {
		return service.me(AuthenticatedUser.current().id());
	}

	@PutMapping("/me")
	@Operation(summary = "Change the current user's display name")
	public MeResponse updateMe(@Valid @RequestBody UpdateMeRequest request) {
		return service.rename(AuthenticatedUser.current().id(), request.displayName());
	}

	@PostMapping("/change-password")
	@Operation(summary = "Change the current user's password",
			description = "Returns a new token; every earlier token stops working.")
	public TokenResponse changePassword(@Valid @RequestBody ChangePasswordRequest request) {
		return service.changePassword(AuthenticatedUser.current().id(), request.currentPassword(),
				request.newPassword());
	}

}
