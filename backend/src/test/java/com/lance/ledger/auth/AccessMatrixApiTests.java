package com.lance.ledger.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.business.MembershipRole;
import com.lance.ledger.business.TestBusinesses;

/**
 * The role matrix (DESIGN.md §5.4, §7.7): anonymous / user / business admin / system admin against each endpoint
 * group. Expected statuses:
 *
 * <pre>
 *                     accounting   members read   members write   /admin
 * anonymous           401          401            401             401
 * user                200          200            403             403
 * business admin      200          200            201             403
 * system admin        404          404            404             200
 * </pre>
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class AccessMatrixApiTests {

	@Autowired
	WebApplicationContext context;

	@Autowired
	JdbcTemplate jdbc;

	long business;
	MockMvc anonymous;
	MockMvc user;
	MockMvc businessAdmin;
	MockMvc systemAdmin;

	@BeforeEach
	void oneOfEachRole() {
		business = TestBusinesses.create(jdbc);
		long userId = TestAuth.createUser(jdbc, "matrix-user", false);
		TestBusinesses.addMember(jdbc, business, userId, MembershipRole.USER);
		anonymous = TestAuth.anonymousMvc(context);
		user = TestAuth.mvcAs(context, userId);
		businessAdmin = TestAuth.mvcAs(context, TestBusinesses.adminOf(jdbc, business));
		systemAdmin = TestAuth.mvcAs(context, TestAuth.createUser(jdbc, "matrix-sysadmin", true));
	}

	@Test
	void anonymous() throws Exception {
		expect(anonymous, accounting(), 401);
		expect(anonymous, membersRead(), 401);
		expect(anonymous, membersWrite(), 401);
		expect(anonymous, admin(), 401);
		expect(anonymous, get("/api/v1/auth/me"), 401);
	}

	@Test
	void publicEndpointsNeedNoToken() throws Exception {
		expect(anonymous, get("/actuator/health"), 200);
		expect(anonymous, get("/v3/api-docs"), 200);
	}

	@Test
	void user() throws Exception {
		expect(user, accounting(), 200);
		expect(user, accountingWrite("1000"), 201);
		expect(user, membersRead(), 200);
		expect(user, membersWrite(), 403);
		expect(user, admin(), 403);
	}

	@Test
	void businessAdmin() throws Exception {
		expect(businessAdmin, accounting(), 200);
		expect(businessAdmin, accountingWrite("1000"), 201);
		expect(businessAdmin, membersRead(), 200);
		expect(businessAdmin, membersWrite(), 201);
		expect(businessAdmin, admin(), 403);
	}

	/** A system admin manages businesses but never sees their books (DESIGN.md §1.2, A1). */
	@Test
	void systemAdmin() throws Exception {
		expect(systemAdmin, accounting(), 404);
		expect(systemAdmin, accountingWrite("1000"), 404);
		expect(systemAdmin, membersRead(), 404);
		expect(systemAdmin, membersWrite(), 404);
		expect(systemAdmin, admin(), 200);
		expect(systemAdmin, get("/api/v1/admin/users"), 200);
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	private MockHttpServletRequestBuilder accounting() {
		return get(TestBusinesses.path(business) + "/reports/trial-balance");
	}

	private MockHttpServletRequestBuilder accountingWrite(String code) {
		return post(TestBusinesses.path(business) + "/accounts").contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\": \"" + code + "\", \"name\": \"Cash\", \"type\": \"ASSET\"}");
	}

	private MockHttpServletRequestBuilder membersRead() {
		return get(TestBusinesses.path(business) + "/members");
	}

	private MockHttpServletRequestBuilder membersWrite() {
		return post(TestBusinesses.path(business) + "/members").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\": \"" + TestAuth.uniqueEmail("matrix-invitee")
					+ "\", \"displayName\": \"Invitee\", \"role\": \"USER\"}");
	}

	private MockHttpServletRequestBuilder admin() {
		return get("/api/v1/admin/businesses/" + business);
	}

	private static void expect(MockMvc mvc, MockHttpServletRequestBuilder request, int status) throws Exception {
		var result = mvc.perform(request).andExpect(status().is(status));
		if (status >= 400) {
			result.andExpect(jsonPath("$.status").value(status));
		}
	}

}
