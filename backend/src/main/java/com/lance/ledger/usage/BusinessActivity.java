package com.lance.ledger.usage;

import java.time.Instant;

import com.lance.ledger.business.BusinessStatus;

/**
 * How much one business posts (DESIGN.md §7.6): counts and a timestamp only, never accounting data. Entries are counted
 * by when they were posted (created), not by their entry date. {@code lastPostedAt} is null if it never posted.
 */
public record BusinessActivity(long id, String name, BusinessStatus status, long memberCount, long entriesLast30Days,
		long totalEntries, Instant lastPostedAt) {
}
