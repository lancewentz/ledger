package com.lance.ledger.common;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.postgresql.util.PSQLException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every error into an RFC 9457 Problem Details response (DESIGN.md §7). The base class already covers Spring
 * MVC's own errors (malformed JSON, bad parameter types, unknown paths, unsupported methods) with the right 4xx status.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	private static final String UNIQUE_VIOLATION = "23505";

	private static final String CHECK_VIOLATION = "23514";

	/** V7 trigger constraints (A4, A5, A6) that the service checks first; a violation here is a conflict. */
	private static final List<String> MEMBERSHIP_CONSTRAINTS = List.of("business_has_admin", "system_has_admin",
			"system_admin_has_no_membership");

	/**
	 * V9 trigger constraints that the service checks first, with the 422 problem each maps to: R11 (a posting on or
	 * before the lock date) and a Retained Earnings account that isn't EQUITY.
	 */
	private static final Map<String, BusinessRuleException> YEAR_END_CONSTRAINTS = Map.of(
			"journal_entry_period_open",
			new BusinessRuleException("period-locked", "Period is locked",
					"The entry is dated on or before the business's lock date. Use a later date."),
			"retained_earnings_is_equity",
			new BusinessRuleException("retained-earnings-not-equity", "Retained Earnings must be an equity account",
					"The Retained Earnings account must be an EQUITY account."));

	/** One field-level validation error in a Problem Details {@code errors} array. */
	public record FieldErrorItem(String field, String message) {
	}

	@ExceptionHandler(ApiException.class)
	ResponseEntity<ProblemDetail> handleApiException(ApiException ex) {
		var response = ResponseEntity.status(ex.status());
		if (ex.status() == HttpStatus.UNAUTHORIZED) {
			response.header(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
		}
		return response.body(ex.toProblemDetail());
	}

	/**
	 * Missing, invalid or expired bearer token, or a token whose user is no longer active (DESIGN.md §7.7). Spring
	 * Security's entry point forwards these here so they use the same Problem Details format.
	 */
	@ExceptionHandler(AuthenticationException.class)
	ResponseEntity<ProblemDetail> handleAuthentication(AuthenticationException ex) {
		var problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
				"A valid bearer token is required. Log in again to get one.");
		problem.setType(ApiException.problemType("unauthorized"));
		problem.setTitle("Authentication required");
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).header(HttpHeaders.WWW_AUTHENTICATE, "Bearer").body(problem);
	}

	/** Authenticated but not allowed, such as a non-system-admin calling {@code /admin}. */
	@ExceptionHandler(AccessDeniedException.class)
	ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex) {
		var problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "You are not allowed to do this.");
		problem.setType(ApiException.problemType("forbidden"));
		problem.setTitle("Forbidden");
		return ResponseEntity.status(HttpStatus.FORBIDDEN).body(problem);
	}

	/**
	 * An unknown property in {@code ?sort=} on a derived Spring Data query. Endpoints backed by a custom {@code @Query}
	 * never raise this (Hibernate fails instead), so they must whitelist sort properties and throw
	 * {@link BadRequestException} themselves.
	 */
	@ExceptionHandler(PropertyReferenceException.class)
	ResponseEntity<ProblemDetail> handleBadSortProperty(PropertyReferenceException ex) {
		return handleApiException(new BadRequestException("Cannot sort by '" + ex.getPropertyName() + "'."));
	}

	/**
	 * A database constraint caught something the service layer did not, for example two concurrent requests creating
	 * the same account code. The service layer checks first, so this is the defense-in-depth path.
	 */
	@ExceptionHandler(DataIntegrityViolationException.class)
	ResponseEntity<ProblemDetail> handleDataIntegrity(DataIntegrityViolationException ex) {
		var constraint = constraintName(ex);
		if (CHECK_VIOLATION.equals(sqlState(ex)) && MEMBERSHIP_CONSTRAINTS.contains(constraint)) {
			log.warn("Membership rule caught by the database, not the service layer", ex);
			var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
					"The change would leave a business without a business admin or the system without a system admin.");
			problem.setType(ApiException.problemType("conflict"));
			problem.setTitle("Conflict");
			return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
		}
		if (CHECK_VIOLATION.equals(sqlState(ex)) && YEAR_END_CONSTRAINTS.containsKey(constraint)) {
			log.warn("Year-end rule {} caught by the database, not the service layer", constraint);
			return handleApiException(YEAR_END_CONSTRAINTS.get(constraint));
		}
		if (UNIQUE_VIOLATION.equals(sqlState(ex))) {
			var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
					"The request conflicts with existing data.");
			problem.setType(ApiException.problemType("conflict"));
			problem.setTitle("Conflict");
			return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
		}
		log.warn("Data integrity violation not caught by the service layer", ex);
		var problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT,
				"The request violates a data integrity rule.");
		problem.setType(ApiException.problemType("integrity-violation"));
		problem.setTitle("Data integrity violation");
		return ResponseEntity.unprocessableContent().body(problem);
	}

	/** Bean validation failures on a request body: 400 with an {@code errors} array of field messages. */
	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		List<FieldErrorItem> errors = new ArrayList<>();
		for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
			errors.add(new FieldErrorItem(fe.getField(), fe.getDefaultMessage()));
		}
		ex.getBindingResult().getGlobalErrors()
			.forEach(ge -> errors.add(new FieldErrorItem(ge.getObjectName(), ge.getDefaultMessage())));
		errors.sort((a, b) -> a.field().compareTo(b.field()));

		ProblemDetail problem = ex.getBody();
		problem.setType(ApiException.problemType("validation-error"));
		problem.setTitle("Validation failed");
		problem.setDetail("The request has " + errors.size() + " invalid field(s).");
		problem.setProperties(Map.of("errors", errors));
		return handleExceptionInternal(ex, problem, headers, status, request);
	}

	/**
	 * The constraint PostgreSQL reports as violated, including the names our triggers raise with
	 * {@code USING CONSTRAINT = ...}. Hibernate only extracts names from PostgreSQL's own constraint messages, so this
	 * reads the server's error fields instead.
	 */
	private static String constraintName(Throwable ex) {
		for (Throwable t = ex; t != null; t = t.getCause()) {
			if (t instanceof PSQLException psql && psql.getServerErrorMessage() != null) {
				return psql.getServerErrorMessage().getConstraint();
			}
		}
		return null;
	}

	private static String sqlState(Throwable ex) {
		for (Throwable t = ex; t != null; t = t.getCause()) {
			if (t instanceof SQLException sql && sql.getSQLState() != null) {
				return sql.getSQLState();
			}
		}
		return null;
	}

}
