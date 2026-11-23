package com.lance.ledger.common;

import org.springframework.http.HttpStatus;

/** 422: the request is well formed but breaks a business rule (DESIGN.md §7.5). */
public class BusinessRuleException extends ApiException {

	public BusinessRuleException(String type, String title, String detail) {
		super(HttpStatus.UNPROCESSABLE_CONTENT, type, title, detail);
	}

}
