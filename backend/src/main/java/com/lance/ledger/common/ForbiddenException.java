package com.lance.ledger.common;

import org.springframework.http.HttpStatus;

/** 403: the caller is known but not allowed to do this, such as using a suspended business (DESIGN.md §7.7). */
public class ForbiddenException extends ApiException {

	public ForbiddenException(String type, String title, String detail) {
		super(HttpStatus.FORBIDDEN, type, title, detail);
	}

}
