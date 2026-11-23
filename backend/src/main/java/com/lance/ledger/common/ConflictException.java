package com.lance.ledger.common;

import org.springframework.http.HttpStatus;

/** 409: the request conflicts with existing data, such as a duplicate account code (DESIGN.md §7.5). */
public class ConflictException extends ApiException {

	public ConflictException(String type, String title, String detail) {
		super(HttpStatus.CONFLICT, type, title, detail);
	}

}
