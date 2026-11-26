package com.lance.ledger.business;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.lance.ledger.TestcontainersConfiguration;

/**
 * System-admin business endpoints (DESIGN.md §7.6) and the suspension rule A2 (§5.4). {@code /admin} is not protected
 * until Phase 5b.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class BusinessAdminApiTests {

	private static final String ADMIN = "/api/v1/admin/businesses";
	private static final String PROBLEMS = "https://ledger.example/problems/";

	@Autowired
	MockMvc mvc;

	String prefix;

	@BeforeEach
	void uniquePrefix() {
		prefix = UUID.randomUUID().toString().substring(0, 8);
	}

	@Test
	void createReturns201WithLocationAndActiveStatus() throws Exception {
		mvc.perform(post(ADMIN).contentType(MediaType.APPLICATION_JSON).content(name("  Acme " + prefix + " ")))
			.andExpect(status().isCreated())
			.andExpect(header().string("Location", matchesPattern(".*" + ADMIN + "/\\d+$")))
			.andExpect(jsonPath("$.id").isNumber())
			.andExpect(jsonPath("$.name").value("Acme " + prefix))
			.andExpect(jsonPath("$.status").value("ACTIVE"))
			.andExpect(jsonPath("$.createdAt").isString())
			.andExpect(jsonPath("$.updatedAt").isString());
	}

	@Test
	void invalidNameIs400() throws Exception {
		mvc.perform(post(ADMIN).contentType(MediaType.APPLICATION_JSON).content(name(" ")))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("name"));
		mvc.perform(post(ADMIN).contentType(MediaType.APPLICATION_JSON).content(name("x".repeat(101))))
			.andExpect(status().isBadRequest());
	}

	@Test
	void getAndRename() throws Exception {
		long id = create("Old " + prefix);

		mvc.perform(get(ADMIN + "/" + id)).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Old " + prefix));
		mvc.perform(put(ADMIN + "/" + id).contentType(MediaType.APPLICATION_JSON).content(name("New " + prefix)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("New " + prefix));
		mvc.perform(get(ADMIN + "/" + id)).andExpect(jsonPath("$.name").value("New " + prefix));
	}

	@Test
	void unknownBusinessIs404() throws Exception {
		mvc.perform(get(ADMIN + "/" + Long.MAX_VALUE))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "not-found"));
		mvc.perform(put(ADMIN + "/" + Long.MAX_VALUE).contentType(MediaType.APPLICATION_JSON).content(name("X")))
			.andExpect(status().isNotFound());
		mvc.perform(post(ADMIN + "/" + Long.MAX_VALUE + "/suspend")).andExpect(status().isNotFound());
		mvc.perform(post(ADMIN + "/" + Long.MAX_VALUE + "/reactivate")).andExpect(status().isNotFound());
	}

	@Test
	void listFiltersByNameAndStatusAndPaginates() throws Exception {
		create(prefix + " Gamma");
		long suspended = create(prefix + " Alpha");
		create(prefix + " Beta");
		mvc.perform(post(ADMIN + "/" + suspended + "/suspend")).andExpect(status().isOk());

		mvc.perform(get(ADMIN).param("q", prefix).param("size", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalElements").value(3))
			.andExpect(jsonPath("$.content", hasSize(2)))
			.andExpect(jsonPath("$.content[0].name").value(prefix + " Alpha"))
			.andExpect(jsonPath("$.content[1].name").value(prefix + " Beta"));
		mvc.perform(get(ADMIN).param("q", prefix.toUpperCase()).param("status", "SUSPENDED"))
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].id").value(suspended));
		mvc.perform(get(ADMIN).param("q", prefix).param("sort", "name,desc"))
			.andExpect(jsonPath("$.content[0].name").value(prefix + " Gamma"));
	}

	@Test
	void badListParametersAre400() throws Exception {
		mvc.perform(get(ADMIN).param("status", "CLOSED")).andExpect(status().isBadRequest());
		mvc.perform(get(ADMIN).param("sort", "nextEntryNumber"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parameter"));
	}

	/** A2: a suspended business answers its members with 403 and keeps its data; reactivating restores access. */
	@Test
	void suspendedBusinessIsForbiddenToMembersUntilReactivated() throws Exception {
		long id = create("Suspend " + prefix);
		var accounts = TestBusinesses.path(id) + "/accounts";
		mvc.perform(post(accounts).contentType(MediaType.APPLICATION_JSON)
				.content("{\"code\": \"1000\", \"name\": \"Cash\", \"type\": \"ASSET\"}"))
			.andExpect(status().isCreated());

		mvc.perform(post(ADMIN + "/" + id + "/suspend"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("SUSPENDED"));

		for (var path : new String[] { accounts, TestBusinesses.path(id) + "/journal-entries",
				TestBusinesses.path(id) + "/reports/trial-balance" }) {
			mvc.perform(get(path))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.type").value(PROBLEMS + "business-suspended"))
				.andExpect(jsonPath("$.status").value(403));
		}
		mvc.perform(post(accounts).contentType(MediaType.APPLICATION_JSON)
				.content("{\"code\": \"1100\", \"name\": \"Bank\", \"type\": \"ASSET\"}"))
			.andExpect(status().isForbidden());
		// System admins can still manage it.
		mvc.perform(get(ADMIN + "/" + id)).andExpect(status().isOk());

		mvc.perform(post(ADMIN + "/" + id + "/reactivate"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("ACTIVE"));
		mvc.perform(get(accounts))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.content[0].code").value("1000"));
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	private static String name(String name) {
		return "{\"name\": \"" + name + "\"}";
	}

	private ResultActions createRaw(String name) throws Exception {
		return mvc.perform(post(ADMIN).contentType(MediaType.APPLICATION_JSON).content(name(name)));
	}

	private long create(String name) throws Exception {
		var json = createRaw(name).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(json, "$.id")).longValue();
	}

}
