package com.lance.ledger.report;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Financial reports of one business (DESIGN.md §7.4). Dates are inclusive ISO dates; a missing {@code asOf} or {@code to} is today. */
@RestController
@RequestMapping("/api/v1/businesses/{businessId}/reports")
@Tag(name = "Reports")
public class ReportController {

	private final ReportService service;

	public ReportController(ReportService service) {
		this.service = service;
	}

	@GetMapping("/trial-balance")
	@Operation(summary = "Trial balance",
			description = "Every account with a non-zero balance as of the date, in the debit or credit column. Revenue and "
					+ "expense cover the current fiscal year; earlier years' income is in retained earnings.")
	public TrialBalance trialBalance(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
		return service.trialBalance(asOf);
	}

	@GetMapping("/balance-sheet")
	@Operation(summary = "Balance sheet",
			description = "Assets = Liabilities + Equity as of the date. Equity shows retained earnings (including earlier "
					+ "fiscal years' income) and the current fiscal year's net income.")
	public BalanceSheet balanceSheet(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
		return service.balanceSheet(asOf);
	}

	@GetMapping("/income-statement")
	@Operation(summary = "Income statement",
			description = "Revenue, expenses and net income for the date range. Without 'from', covers all time.")
	public IncomeStatement incomeStatement(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
		return service.incomeStatement(from, to);
	}

}
