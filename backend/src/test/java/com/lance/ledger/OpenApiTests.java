package com.lance.ledger;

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

	@Autowired
	MockMvc mvc;

	@Test
	void apiDocsDescribeTheAccountsApi() throws Exception {
		mvc.perform(get("/v3/api-docs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.info.title").value("Ledger API"))
			.andExpect(jsonPath("$.paths['/api/v1/accounts'].get").exists())
			.andExpect(jsonPath("$.paths['/api/v1/accounts'].post").exists())
			.andExpect(jsonPath("$.paths['/api/v1/accounts/{id}'].put").exists())
			.andExpect(jsonPath("$.paths['/api/v1/accounts/{id}/deactivate'].post").exists())
			.andExpect(jsonPath("$.paths['/api/v1/accounts/{id}/activate'].post").exists());
	}

	@Test
	void swaggerUiIsServed() throws Exception {
		mvc.perform(get("/swagger-ui.html")).andExpect(status().is3xxRedirection());
	}

}
