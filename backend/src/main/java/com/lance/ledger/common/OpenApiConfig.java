package com.lance.ledger.common;

import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;

/** OpenAPI metadata. The spec is at {@code /v3/api-docs} and Swagger UI at {@code /swagger-ui.html}. */
@Configuration(proxyBeanMethods = false)
@OpenAPIDefinition(info = @Info(title = "Ledger API", version = "v1",
		description = "Double-entry bookkeeping. Money is sent as strings, for example \"1250.00\"."))
class OpenApiConfig {

}
