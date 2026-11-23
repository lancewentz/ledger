package com.lance.ledger.common;

import org.springframework.http.HttpStatus;

/** 400: a query parameter has a value the endpoint does not accept, for example an unknown {@code ?sort=} property. */
public class BadRequestException extends ApiException {

	public BadRequestException(String detail) {
		super(HttpStatus.BAD_REQUEST, "invalid-parameter", "Invalid request parameter", detail);
	}

}
