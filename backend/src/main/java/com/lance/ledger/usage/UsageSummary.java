package com.lance.ledger.usage;

/**
 * Installation-wide usage for system admins (DESIGN.md §7.6). User counts leave out system admins: they run the
 * installation rather than use it.
 *
 * @param activeUsers users with status ACTIVE
 * @param usersLoggedInLast7Days users (any status) whose last login is in the last 7 days
 * @param usersLoggedInLast30Days the same for the last 30 days
 * @param invitedUsers users who were invited and have not activated their account
 * @param activeBusinesses businesses with status ACTIVE
 * @param businessesPostedLast30Days businesses (any status) with at least one entry posted in the last 30 days
 * @param entriesPostedLast30Days journal entries posted in the last 30 days, reversals included
 */
public record UsageSummary(long activeUsers, long usersLoggedInLast7Days, long usersLoggedInLast30Days,
		long invitedUsers, long activeBusinesses, long businessesPostedLast30Days, long entriesPostedLast30Days) {
}
