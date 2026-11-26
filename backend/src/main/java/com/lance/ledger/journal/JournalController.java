package com.lance.ledger.journal;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.SortDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import com.lance.ledger.business.CurrentBusiness;
import com.lance.ledger.common.PageResponse;
import com.lance.ledger.common.Search;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Journal entries of one business (DESIGN.md §7.3). The business access check validates {@code businessId} and puts it
 * in scope before any method here runs. There is no PUT or DELETE (R5): a mistake is corrected by reversing it.
 */
@RestController
@RequestMapping("/api/v1/businesses/{businessId}/journal-entries")
@Tag(name = "Journal entries")
public class JournalController {

	private static final List<String> SORTABLE = List.of("entryDate", "entryNumber", "createdAt");

	private final JournalService service;
	private final CurrentBusiness currentBusiness;

	public JournalController(JournalService service, CurrentBusiness currentBusiness) {
		this.service = service;
		this.currentBusiness = currentBusiness;
	}

	@GetMapping
	@Operation(summary = "List journal entries",
			description = "Filters: from, to (inclusive entry dates), accountId (entries with a line on that account), "
					+ "q (searches description and reference). Default order: newest entry date first.")
	public PageResponse<JournalEntrySummary> list(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Long accountId, @RequestParam(required = false) String q,
			@PageableDefault(size = 20) @SortDefault.SortDefaults({
					@SortDefault(sort = "entryDate", direction = Sort.Direction.DESC),
					@SortDefault(sort = "entryNumber", direction = Sort.Direction.DESC) }) Pageable pageable) {
		Search.requireSortable(pageable, SORTABLE);
		return PageResponse.of(service.list(from, to, accountId, q, pageable));
	}

	@GetMapping("/{id}")
	@Operation(summary = "Get a journal entry with its lines")
	public JournalEntryResponse get(@PathVariable long id) {
		return service.get(id);
	}

	@PostMapping
	@Operation(summary = "Post a journal entry", description = "Validated against posting rules R1–R6 and R10.")
	public ResponseEntity<JournalEntryResponse> post(@Valid @RequestBody JournalEntryRequest request) {
		return created(service.post(request));
	}

	@PostMapping("/{id}/reverse")
	@Operation(summary = "Reverse a journal entry",
			description = "Posts a mirror-image entry that swaps every debit and credit. An entry can be reversed "
					+ "only once (409). Body is optional: entryDate defaults to today, description to "
					+ "'Reversal of entry #N: ...'.")
	public ResponseEntity<JournalEntryResponse> reverse(@PathVariable long id,
			@Valid @RequestBody(required = false) ReverseRequest request) {
		return created(service.reverse(id, request));
	}

	private ResponseEntity<JournalEntryResponse> created(JournalEntryResponse entry) {
		var location = ServletUriComponentsBuilder.fromCurrentContextPath()
			.path("/api/v1/businesses/{businessId}/journal-entries/{id}")
			.buildAndExpand(currentBusiness.id(), entry.id())
			.toUri();
		return ResponseEntity.created(location).body(entry);
	}

}
