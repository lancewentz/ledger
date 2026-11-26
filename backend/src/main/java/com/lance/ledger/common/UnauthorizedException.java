package com.lance.ledger.common;

import org.springframework.http.HttpStatus;

/** 401: the caller could not be authenticated, such as a failed login (DESIGN.md §7.7). */
public class UnauthorizedException extends ApiException {

	public UnauthorizedException(String type, String title, String detail) {
		super(HttpStatus.UNAUTHORIZED, type, title, detail);
	}

}
