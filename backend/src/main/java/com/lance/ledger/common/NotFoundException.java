package com.lance.ledger.common;

import org.springframework.http.HttpStatus;

/** 404: the resource named in the URL does not exist. */
public class NotFoundException extends ApiException {

	public NotFoundException(String resource, Object id) {
		super(HttpStatus.NOT_FOUND, "not-found", resource + " not found", resource + " " + id + " does not exist.");
	}

}
