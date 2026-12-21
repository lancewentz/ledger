package com.lance.ledger.usage;

import java.time.Clock;
import java.time.Duration;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lance.ledger.business.BusinessStatus;
import com.lance.ledger.common.Search;

/** Usage statistics for system admins (DESIGN.md §6.8, §7.6), computed live; nothing is stored but last logins. */
@Service
@Transactional(readOnly = true)
public class UsageService {

	/** The "recent" window, in days. */
	public static final int WINDOW_DAYS = 30;

	private final UsageRepository repository;
	private final Clock clock;

	public UsageService(UsageRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	public UsageSummary summary() {
		var now = clock.instant();
		return repository.summary(now.minus(Duration.ofDays(7)), now.minus(Duration.ofDays(WINDOW_DAYS)));
	}

	public Page<BusinessActivity> businesses(BusinessStatus status, String q, Pageable pageable) {
		var since = clock.instant().minus(Duration.ofDays(WINDOW_DAYS));
		return repository.businesses(since, status, Search.likePattern(q), pageable);
	}

}
