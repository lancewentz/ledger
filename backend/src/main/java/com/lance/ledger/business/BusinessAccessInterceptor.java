package com.lance.ledger.business;

import java.util.Map;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import com.lance.ledger.auth.CurrentUser;
import com.lance.ledger.common.BadRequestException;
import com.lance.ledger.common.ForbiddenException;
import com.lance.ledger.common.NotFoundException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Access check for every {@code /api/v1/businesses/{businessId}/...} request (DESIGN.md §5.4):
 * <ul>
 * <li>A1: the business must exist and the caller must be an active member, otherwise 404, so ids can't be probed;</li>
 * <li>A2: a suspended business answers its members with 403 {@code business-suspended}.</li>
 * </ul>
 * On success the business becomes the {@link BusinessContext} for the rest of the request.
 */
@Component
class BusinessAccessInterceptor implements HandlerInterceptor {

	static final String PATH_VARIABLE = "businessId";

	/** Request attribute holding the business that was in scope before this request, restored afterwards. */
	private static final String PREVIOUS = BusinessAccessInterceptor.class.getName() + ".previous";

	private final BusinessRepository businesses;
	private final BusinessMembership membership;
	private final CurrentUser currentUser;

	BusinessAccessInterceptor(BusinessRepository businesses, BusinessMembership membership, CurrentUser currentUser) {
		this.businesses = businesses;
		this.membership = membership;
		this.currentUser = currentUser;
	}

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		var businessId = businessId(request);
		if (businessId == null) {
			return true; // not a business-scoped handler, e.g. an unknown path that will 404 on its own
		}
		var business = businesses.findById(businessId).orElse(null);
		if (business == null || !membership.isActiveMember(currentUser.id(), businessId)) {
			throw new NotFoundException("Business", businessId);
		}
		if (business.getStatus() == BusinessStatus.SUSPENDED) {
			throw new ForbiddenException("business-suspended", "Business is suspended",
					"Business " + businessId + " is suspended. Contact a system administrator.");
		}
		request.setAttribute(PREVIOUS, BusinessContext.currentOrNull());
		BusinessContext.set(businessId);
		return true;
	}

	@Override
	public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
			Exception ex) {
		if (request.getAttribute(PREVIOUS) instanceof Long previous) {
			BusinessContext.set(previous);
		}
		else {
			BusinessContext.clear();
		}
	}

	private static Long businessId(HttpServletRequest request) {
		@SuppressWarnings("unchecked")
		var variables = (Map<String, String>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
		var raw = variables == null ? null : variables.get(PATH_VARIABLE);
		if (raw == null) {
			return null;
		}
		try {
			return Long.valueOf(raw);
		}
		catch (NumberFormatException ex) {
			throw new BadRequestException("Business id '" + raw + "' is not a number.");
		}
	}

}
