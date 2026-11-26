package com.lance.ledger;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** The OpenAPI spec and Swagger UI are served (DESIGN.md §3). */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class OpenApiTests {

	private static final String ACCOUNTS = "/api/v1/businesses/{businessId}/accounts";

	@Autowired
	MockMvc mvc;

	@Test
	void apiDocsDescribeTheBusinessScopedAccountsApi() throws Exception {
		mvc.perform(get("/v3/api-docs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.info.title").value("Ledger API"))
			.andExpect(jsonPath("$.paths['" + ACCOUNTS + "'].get").exists())
			.andExpect(jsonPath("$.paths['" + ACCOUNTS + "'].post").exists())
			.andExpect(jsonPath("$.paths['" + ACCOUNTS + "/{id}'].put").exists())
			.andExpect(jsonPath("$.paths['" + ACCOUNTS + "/{id}/deactivate'].post").exists())
			.andExpect(jsonPath("$.paths['" + ACCOUNTS + "/{id}/activate'].post").exists())
			.andExpect(jsonPath("$.paths['/api/v1/admin/businesses'].post").exists())
			.andExpect(jsonPath("$.paths['/api/v1/accounts']").doesNotExist());
	}

	@Test
	void businessIdIsADocumentedPathParameter() throws Exception {
		mvc.perform(get("/v3/api-docs"))
			.andExpect(jsonPath("$.paths['" + ACCOUNTS + "/{id}'].put.parameters[?(@.in == 'path')].name",
					hasItem("businessId")))
			.andExpect(jsonPath("$.paths['/api/v1/businesses/{businessId}/reports/trial-balance'].get"
					+ ".parameters[?(@.name == 'businessId')].required", hasItem(true)));
	}

	@Test
	void swaggerUiIsServed() throws Exception {
		mvc.perform(get("/swagger-ui.html")).andExpect(status().is3xxRedirection());
	}

}
