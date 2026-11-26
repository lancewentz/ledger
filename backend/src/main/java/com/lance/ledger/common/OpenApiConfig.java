package com.lance.ledger.common;

import java.util.List;
import java.util.Objects;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.PathParameter;

/** OpenAPI metadata. The spec is at {@code /v3/api-docs} and Swagger UI at {@code /swagger-ui.html}. */
@Configuration(proxyBeanMethods = false)
@OpenAPIDefinition(info = @Info(title = "Ledger API", version = "v1",
		description = "Double-entry bookkeeping. Money is sent as strings, for example \"1250.00\". Accounting "
				+ "endpoints are scoped to one business: /api/v1/businesses/{businessId}/... Log in with POST "
				+ "/api/v1/auth/login and send the token as 'Authorization: Bearer <token>'."),
		security = @SecurityRequirement(name = "bearer"))
@SecurityScheme(name = "bearer", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
class OpenApiConfig {

	private static final String BUSINESS_ID = "businessId";

	/**
	 * Business-scoped controllers don't declare {@code businessId} as a method parameter (the access check reads it
	 * from the path), so springdoc would leave it undocumented. This adds it to every operation whose path has it.
	 */
	@Bean
	OpenApiCustomizer businessIdPathParameter() {
		return openApi -> {
			if (openApi.getPaths() == null) {
				return;
			}
			openApi.getPaths().forEach((path, item) -> {
				if (!path.contains("{" + BUSINESS_ID + "}")) {
					return;
				}
				for (var operation : item.readOperations()) {
					List<Parameter> parameters = Objects.requireNonNullElse(operation.getParameters(), List.of());
					if (parameters.stream().noneMatch(p -> BUSINESS_ID.equals(p.getName()) && "path".equals(p.getIn()))) {
						operation.addParametersItem(new PathParameter().name(BUSINESS_ID)
							.description("The business whose books this operation works on")
							.schema(new IntegerSchema().format("int64")));
					}
				}
			});
		};
	}

}
