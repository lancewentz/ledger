package com.lance.ledger.auth;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.lance.ledger.auth.AuthDtos.ChangePasswordRequest;
import com.lance.ledger.auth.AuthDtos.LoginRequest;
import com.lance.ledger.auth.AuthDtos.LoginResponse;
import com.lance.ledger.auth.AuthDtos.MeResponse;
import com.lance.ledger.auth.AuthDtos.TokenResponse;
import com.lance.ledger.auth.AuthDtos.UpdateMeRequest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Login and the current user (DESIGN.md §7.1). Activation and password reset arrive in Phase 5c. */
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
