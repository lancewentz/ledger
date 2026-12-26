package com.lance.ledger.business;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.account.StarterChartService;
import com.lance.ledger.common.NotFoundException;
import com.lance.ledger.common.Search;

/** System-admin management of businesses (DESIGN.md §7.6). Suspending keeps all data; it only blocks members (A2). */
@Service
@Transactional(readOnly = true)
public class BusinessService {

	private final BusinessRepository businesses;
	private final MembershipRepository memberships;
	private final MemberService members;
	private final StarterChartService starterChart;
	private final JdbcTemplate jdbc;

	public BusinessService(BusinessRepository businesses, MembershipRepository memberships, MemberService members,
			StarterChartService starterChart, JdbcTemplate jdbc) {
		this.businesses = businesses;
		this.memberships = memberships;
		this.members = members;
		this.starterChart = starterChart;
		this.jdbc = jdbc;
	}

	public Page<BusinessResponse> list(BusinessStatus status, String q, Pageable pageable) {
		var page = businesses.search(status, Search.likePattern(q), pageable);
		var counts = memberCounts(page.map(Business::getId).getContent());
		return page.map(b -> BusinessResponse.from(b, counts.getOrDefault(b.getId(), 0L)));
	}

	public BusinessResponse get(long id) {
		return toResponse(find(id));
	}

	/**
	 * Creates the business, its first business admin and, if asked, the starter chart of accounts (DESIGN.md §5.6) in
	 * one transaction: A4 holds at commit, and a failure leaves no business behind.
	 */
	@Transactional
	public BusinessResponse create(BusinessCreateRequest request) {
		var business = businesses.saveAndFlush(new Business(request.name().strip()));
		members.invite(business.getId(), request.admin().email(), request.admin().displayName(),
				MembershipRole.BUSINESS_ADMIN);
		if (request.wantsStarterChart()) {
			scopeTransactionTo(business.getId());
			starterChart.addTo(business.getId());
		}
		return toResponse(business);
	}

	/**
	 * Puts {@code businessId} in scope for row-level security for the rest of the current transaction, as
	 * {@link BusinessScopedTransactionManager} does at the start of a business request. Onboarding needs it because its
	 * transaction starts before the business exists. {@code is_local = true} ends the setting with the transaction.
	 */
	private void scopeTransactionTo(long businessId) {
		jdbc.queryForObject("SELECT set_config('app.business_id', ?, true)", String.class, Long.toString(businessId));
	}

	@Transactional
	public BusinessResponse rename(long id, BusinessRequest request) {
		var business = find(id);
		business.rename(request.name().strip());
		businesses.flush();
		return toResponse(business);
	}

	@Transactional
	public BusinessResponse suspend(long id) {
		return setStatus(id, BusinessStatus.SUSPENDED);
	}

	@Transactional
	public BusinessResponse reactivate(long id) {
		return setStatus(id, BusinessStatus.ACTIVE);
	}

	private BusinessResponse setStatus(long id, BusinessStatus status) {
		var business = find(id);
		business.setStatus(status);
		businesses.flush();
		return toResponse(business);
	}

	private Business find(long id) {
		return businesses.findById(id).orElseThrow(() -> new NotFoundException("Business", id));
	}

	private BusinessResponse toResponse(Business business) {
		return BusinessResponse.from(business, memberCounts(List.of(business.getId())).getOrDefault(business.getId(), 0L));
	}

	private Map<Long, Long> memberCounts(List<Long> businessIds) {
		if (businessIds.isEmpty()) {
			return Map.of();
		}
		return memberships.activeMembersPerBusiness(businessIds).stream()
			.collect(Collectors.toMap(MembershipRepository.CountRow::getId, MembershipRepository.CountRow::getCount));
	}

}
