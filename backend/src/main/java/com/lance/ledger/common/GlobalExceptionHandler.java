package com.lance.ledger.common;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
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

	/** One field-level validation error in a Problem Details {@code errors} array. */
	public record FieldErrorItem(String field, String message) {
	}

	@ExceptionHandler(ApiException.class)
	ResponseEntity<ProblemDetail> handleApiException(ApiException ex) {
		return ResponseEntity.status(ex.status()).body(ex.toProblemDetail());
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

	private static String sqlState(Throwable ex) {
		for (Throwable t = ex; t != null; t = t.getCause()) {
			if (t instanceof SQLException sql && sql.getSQLState() != null) {
				return sql.getSQLState();
			}
		}
		return null;
	}

}
