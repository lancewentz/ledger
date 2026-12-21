package com.lance.ledger.usage;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.lance.ledger.business.BusinessStatus;

/**
 * Usage counts across the whole installation (DESIGN.md §6.8). Journal entries are counted only through the V12
 * function {@code business_activity}, because row-level security hides them from the application role when no business
 * is in scope. Nothing here reads amounts, accounts or descriptions.
 */
@Repository
class UsageRepository {

	/**
	 * {@code ?sort=} property → SQL. The SQL comes only from this map, never from the request. Never-posted businesses
	 * count as the least recently active, so they come first when sorting by last posted ascending.
	 */
	static final Map<String, String> SORT_COLUMNS = Map.of(
			"name", "b.name",
			"status", "b.status",
			"memberCount", "member_count",
			"entriesLast30Days", "entries_last_30_days",
			"totalEntries", "total_entries",
			"lastPostedAt", "a.last_posted_at");

	private static final String ACTIVITY_FROM = """
			  FROM business b
			  LEFT JOIN business_activity(:since) a ON a.business_id = b.id
			  LEFT JOIN (SELECT business_id, count(*) AS members FROM business_membership
			              WHERE active GROUP BY business_id) m ON m.business_id = b.id
			 WHERE (CAST(:status AS VARCHAR) IS NULL OR b.status = :status)
			   AND lower(b.name) LIKE :pattern ESCAPE '!'
			""";

	private final NamedParameterJdbcTemplate jdbc;

	UsageRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * The summary counts (system admins are not counted as users). {@code weekStart} and {@code since} are the starts
	 * of the 7- and 30-day windows.
	 */
	UsageSummary summary(Instant weekStart, Instant since) {
		var params = new MapSqlParameterSource("week", utc(weekStart)).addValue("since", utc(since));
		return jdbc.queryForObject("""
				WITH a AS (SELECT * FROM business_activity(:since)),
				     u AS (SELECT * FROM app_user WHERE NOT system_admin)
				SELECT (SELECT count(*) FROM u WHERE status = 'ACTIVE') AS active_users,
				       (SELECT count(*) FROM u WHERE last_login_at >= :week) AS logged_in_week,
				       (SELECT count(*) FROM u WHERE last_login_at >= :since) AS logged_in_window,
				       (SELECT count(*) FROM u WHERE status = 'INVITED') AS invited_users,
				       (SELECT count(*) FROM business WHERE status = 'ACTIVE') AS active_businesses,
				       (SELECT count(*) FROM a WHERE entries_since > 0) AS posting_businesses,
				       (SELECT coalesce(sum(entries_since), 0) FROM a) AS entries
				""", params, (rs, n) -> new UsageSummary(rs.getLong("active_users"),
						rs.getLong("logged_in_week"), rs.getLong("logged_in_window"), rs.getLong("invited_users"),
						rs.getLong("active_businesses"), rs.getLong("posting_businesses"), rs.getLong("entries")));
	}

	/**
	 * One page of businesses with their activity since {@code since}. A null {@code status} means "any";
	 * {@code pattern} is a {@code Search.likePattern} on the name. The sort must use {@link #SORT_COLUMNS} keys.
	 */
	Page<BusinessActivity> businesses(Instant since, BusinessStatus status, String pattern, Pageable pageable) {
		var params = new MapSqlParameterSource("since", utc(since))
			.addValue("status", status == null ? null : status.name())
			.addValue("pattern", pattern)
			.addValue("limit", pageable.getPageSize())
			.addValue("offset", pageable.getOffset());
		long total = jdbc.queryForObject("SELECT count(*)" + ACTIVITY_FROM, params, Long.class);
		List<BusinessActivity> rows = jdbc.query("""
				SELECT b.id, b.name, b.status, coalesce(m.members, 0) AS member_count,
				       coalesce(a.entries_since, 0) AS entries_last_30_days,
				       coalesce(a.total_entries, 0) AS total_entries, a.last_posted_at
				""" + ACTIVITY_FROM + " ORDER BY " + orderBy(pageable.getSort()) + """
				 LIMIT :limit OFFSET :offset
				""", params, (rs, n) -> {
					var lastPosted = rs.getObject("last_posted_at", OffsetDateTime.class);
					return new BusinessActivity(rs.getLong("id"), rs.getString("name"),
							BusinessStatus.valueOf(rs.getString("status")), rs.getLong("member_count"),
							rs.getLong("entries_last_30_days"), rs.getLong("total_entries"),
							lastPosted == null ? null : lastPosted.toInstant());
				});
		return new PageImpl<>(rows, pageable, total);
	}

	/** PostgreSQL's JDBC driver binds an {@link OffsetDateTime} as TIMESTAMPTZ, with no JVM time zone involved. */
	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

	/** ORDER BY from the requested sort, then name and id so pages are stable. NULL last-posted counts as oldest. */
	private static String orderBy(Sort sort) {
		var parts = new StringBuilder();
		for (Sort.Order order : sort) {
			parts.append(SORT_COLUMNS.get(order.getProperty()))
				.append(order.isAscending() ? " ASC NULLS FIRST" : " DESC NULLS LAST")
				.append(", ");
		}
		return parts.append("b.name, b.id").toString();
	}

}
