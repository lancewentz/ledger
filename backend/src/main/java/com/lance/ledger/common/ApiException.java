package com.lance.ledger.common;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/**
 * Base for errors the API reports as RFC 9457 Problem Details (DESIGN.md §7). Subclasses fix the HTTP status;
 * callers give a short problem-type slug, a stable title and a request-specific detail.
 */
public abstract class ApiException extends RuntimeException {

	public static final String PROBLEM_TYPE_BASE = "https://ledger.example/problems/";

	private final HttpStatus status;
	private final String type;
	private final String title;

	protected ApiException(HttpStatus status, String type, String title, String detail) {
		super(detail);
		this.status = status;
		this.type = type;
		this.title = title;
	}

	public HttpStatus status() {
		return status;
	}

	public ProblemDetail toProblemDetail() {
		var problem = ProblemDetail.forStatusAndDetail(status, getMessage());
		problem.setType(problemType(type));
		problem.setTitle(title);
		return problem;
	}

	public static URI problemType(String slug) {
		return URI.create(PROBLEM_TYPE_BASE + slug);
	}

}
