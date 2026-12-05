package com.lance.ledger.report;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.lance.ledger.account.AccountSubtype;
import com.lance.ledger.account.AccountType;
import com.lance.ledger.business.CurrentBusiness;

/**
 * Read-only SQL aggregations over posted journal lines for the ledger and reports, always for the current business
 * (DESIGN.md §2 rule 9; row-level security applies the same filter underneath). Date bounds are inclusive and optional;
 * a null bound is left out of the query rather than compared with NULL.
 */
@Repository
class ReportRepository {

	/**
	 * Posted totals for one account over a date range. Balances follow from {@link AccountType#balance}. The computed
	 * "Retained earnings" row has no account, so its {@code accountId} and {@code code} are null.
	 */
	record AccountTotals(Long accountId, String code, String name, AccountType type, AccountSubtype subtype,
			BigDecimal debits, BigDecimal credits) {

		BigDecimal balance() {
			return type.balance(debits, credits);
		}
	}

	/**
	 * Totals as of a date with the year split at the fiscal year start (DESIGN.md §5.5): balance-sheet accounts cover
	 * all time; revenue, expense and draws accounts only the current fiscal year. {@code priorYearsClosed} is what the
	 * earlier years close into retained earnings: revenue minus expense minus draws, dated before the fiscal year.
	 */
	record YearSplitTotals(List<AccountTotals> accounts, BigDecimal priorYearsClosed) {
	}

	/** One posted line on an account, with its entry header. */
	record LedgerRow(long entryId, long entryNumber, LocalDate entryDate, String description, String reference,
			int lineNumber, BigDecimal debit, BigDecimal credit, String memo) {
	}

	private final NamedParameterJdbcTemplate jdbc;
	private final CurrentBusiness currentBusiness;

	ReportRepository(NamedParameterJdbcTemplate jdbc, CurrentBusiness currentBusiness) {
		this.jdbc = jdbc;
		this.currentBusiness = currentBusiness;
	}

	/** Totals per account with at least one line dated in {@code [from, to]}, ordered by account code. */
	List<AccountTotals> totalsByAccount(LocalDate from, LocalDate to) {
		var params = new MapSqlParameterSource("businessId", currentBusiness.id());
		var sql = """
				SELECT a.id, a.code, a.name, a.type, a.subtype, SUM(l.debit) AS debits, SUM(l.credit) AS credits
				  FROM journal_line l
				  JOIN journal_entry e ON e.id = l.entry_id AND e.business_id = l.business_id
				  JOIN account a ON a.id = l.account_id AND a.business_id = l.business_id
				 WHERE l.business_id = :businessId""" + dateRange(from, to, params) + """

				 GROUP BY a.id
				 ORDER BY a.code
				""";
		return jdbc.query(sql, params, (rs, n) -> totals(rs));
	}

	/**
	 * One query, so one snapshot: the accounts' totals through {@code asOf}, with revenue, expense and draws lines dated
	 * before {@code fiscalYearStart} taken out and summed (credits − debits) into what prior years close. An account
	 * whose lines are all closed comes back with zero totals.
	 */
	YearSplitTotals totalsSplitAt(LocalDate fiscalYearStart, LocalDate asOf) {
		var params = new MapSqlParameterSource("businessId", currentBusiness.id()).addValue("fyStart", fiscalYearStart)
			.addValue("asOf", asOf);
		var prior = new BigDecimal[] { new BigDecimal("0.00") };
		var accounts = jdbc.query("""
				SELECT a.id, a.code, a.name, a.type, a.subtype,
				       COALESCE(SUM(l.debit)  FILTER (WHERE NOT x.closes OR e.entry_date >= :fyStart), 0.00) AS debits,
				       COALESCE(SUM(l.credit) FILTER (WHERE NOT x.closes OR e.entry_date >= :fyStart), 0.00) AS credits,
				       COALESCE(SUM(l.credit - l.debit) FILTER (WHERE x.closes AND e.entry_date < :fyStart), 0.00)
				           AS prior_closed
				  FROM journal_line l
				  JOIN journal_entry e ON e.id = l.entry_id AND e.business_id = l.business_id
				  JOIN account a ON a.id = l.account_id AND a.business_id = l.business_id
				 CROSS JOIN LATERAL (SELECT a.type IN ('REVENUE', 'EXPENSE')
				                            OR a.subtype IS NOT DISTINCT FROM 'DRAWS' AS closes) x
				 WHERE l.business_id = :businessId AND e.entry_date <= :asOf
				 GROUP BY a.id
				 ORDER BY a.code
				""", params, (rs, n) -> {
			prior[0] = prior[0].add(rs.getBigDecimal("prior_closed"));
			return totals(rs);
		});
		return new YearSplitTotals(accounts, prior[0]);
	}

	/** Debit and credit totals for one account over lines dated before {@code before}. */
	BigDecimal[] totalsBefore(long accountId, LocalDate before) {
		var params = new MapSqlParameterSource("accountId", accountId).addValue("before", before)
			.addValue("businessId", currentBusiness.id());
		return jdbc.queryForObject("""
				SELECT COALESCE(SUM(l.debit), 0.00) AS debits, COALESCE(SUM(l.credit), 0.00) AS credits
				  FROM journal_line l
				  JOIN journal_entry e ON e.id = l.entry_id AND e.business_id = l.business_id
				 WHERE l.business_id = :businessId AND l.account_id = :accountId AND e.entry_date < :before
				""", params, (rs, n) -> new BigDecimal[] { rs.getBigDecimal("debits"), rs.getBigDecimal("credits") });
	}

	/** Lines on one account dated in {@code [from, to]}, in posting order: date, entry number, line number. */
	List<LedgerRow> ledgerRows(long accountId, LocalDate from, LocalDate to) {
		var params = new MapSqlParameterSource("accountId", accountId).addValue("businessId", currentBusiness.id());
		var sql = """
				SELECT e.id AS entry_id, e.entry_number, e.entry_date, e.description, e.reference,
				       l.line_number, l.debit, l.credit, l.memo
				  FROM journal_line l
				  JOIN journal_entry e ON e.id = l.entry_id AND e.business_id = l.business_id
				 WHERE l.business_id = :businessId AND l.account_id = :accountId""" + dateRange(from, to, params) + """

				 ORDER BY e.entry_date, e.entry_number, l.line_number
				""";
		return jdbc.query(sql, params, (rs, n) -> new LedgerRow(rs.getLong("entry_id"), rs.getLong("entry_number"),
				rs.getObject("entry_date", LocalDate.class), rs.getString("description"), rs.getString("reference"),
				rs.getInt("line_number"), rs.getBigDecimal("debit"), rs.getBigDecimal("credit"), rs.getString("memo")));
	}

	private static AccountTotals totals(ResultSet rs) throws SQLException {
		var subtype = rs.getString("subtype");
		return new AccountTotals(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
				AccountType.valueOf(rs.getString("type")), subtype == null ? null : AccountSubtype.valueOf(subtype),
				rs.getBigDecimal("debits"), rs.getBigDecimal("credits"));
	}

	private static String dateRange(LocalDate from, LocalDate to, MapSqlParameterSource params) {
		var sql = new StringBuilder();
		if (from != null) {
			sql.append(" AND e.entry_date >= :from");
			params.addValue("from", from);
		}
		if (to != null) {
			sql.append(" AND e.entry_date <= :to");
			params.addValue("to", to);
		}
		return sql.toString();
	}

}
