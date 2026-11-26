package com.lance.ledger.business;

/** A suspended business keeps its data, but its members cannot reach it (DESIGN.md §5.4, A2). */
public enum BusinessStatus {
	ACTIVE, SUSPENDED
}
