package com.lance.ledger.report;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * {@code GET /businesses/{businessId}/accounts/{id}/ledger} (DESIGN.md §7.2). Lives with the reports, which share its
 * queries.
 */
@RestController
@RequestMapping("/api/v1/businesses/{businessId}/accounts")
@Tag(name = "Accounts")
public class LedgerController {

	private final ReportService service;

	public LedgerController(ReportService service) {
		this.service = service;
	}

	@GetMapping("/{id}/ledger")
	@Operation(summary = "Account general ledger",
			description = "Opening balance (everything before 'from'), each line in the range with a running balance, "
					+ "and the closing balance. Both dates are optional and inclusive.")
	public AccountLedger ledger(@PathVariable long id,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
		return service.ledger(id, from, to);
	}

}
