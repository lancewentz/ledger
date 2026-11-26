package com.lance.ledger.business;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Runs the access check on every {@code /api/v1/businesses/{businessId}/...} request and exposes the current business. */
@Configuration(proxyBeanMethods = false)
class BusinessConfig implements WebMvcConfigurer {

	private final BusinessAccessInterceptor accessInterceptor;

	BusinessConfig(BusinessAccessInterceptor accessInterceptor) {
		this.accessInterceptor = accessInterceptor;
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(accessInterceptor).addPathPatterns("/api/v1/businesses/{businessId}/**");
	}

	@Bean
	static CurrentBusiness currentBusiness() {
		return BusinessContext::requireId;
	}

}
