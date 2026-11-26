package com.lance.ledger.business;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.common.NotFoundException;
import com.lance.ledger.common.Search;

/** System-admin management of businesses (DESIGN.md §7.6). Suspending keeps all data; it only blocks members (A2). */
@Service
@Transactional(readOnly = true)
public class BusinessService {

	private final BusinessRepository businesses;

	public BusinessService(BusinessRepository businesses) {
		this.businesses = businesses;
	}

	public Page<BusinessResponse> list(BusinessStatus status, String q, Pageable pageable) {
		return businesses.search(status, Search.likePattern(q), pageable).map(BusinessResponse::from);
	}

	public BusinessResponse get(long id) {
		return BusinessResponse.from(find(id));
	}

	@Transactional
	public BusinessResponse create(BusinessRequest request) {
		return BusinessResponse.from(businesses.saveAndFlush(new Business(request.name().strip())));
	}

	@Transactional
	public BusinessResponse rename(long id, BusinessRequest request) {
		var business = find(id);
		business.rename(request.name().strip());
		businesses.flush();
		return BusinessResponse.from(business);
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
		return BusinessResponse.from(business);
	}

	private Business find(long id) {
		return businesses.findById(id).orElseThrow(() -> new NotFoundException("Business", id));
	}

}
