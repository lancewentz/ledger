package com.lance.ledger.business;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;
import com.lance.ledger.TestcontainersConfiguration;
import com.lance.ledger.auth.TestAuth;

/** Year-end settings (DESIGN.md §5.5, §7.5, Phase 9): reading, each validation rule, roles, and the V9 triggers. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class SettingsApiTests {

	private static final String PROBLEMS = "https://ledger.example/problems/";

	@Autowired
	WebApplicationContext context;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	JdbcConnectionDetails db;

	long business;
	long admin;
	long user;
	String settings;
	MockMvc asAdmin;
	MockMvc asUser;
	long equity;
	long revenue;

	@BeforeEach
	void businessWithAnAdminAUserAndTwoAccounts() throws Exception {
		business = TestBusinesses.create(jdbc);
		admin = TestBusinesses.adminOf(jdbc, business);
		user = TestAuth.createUser(jdbc, "settings", false);
		TestBusinesses.addMember(jdbc, business, user, MembershipRole.USER);
		settings = TestBusinesses.path(business) + "/settings";
		asAdmin = TestAuth.mvcAs(context, admin);
		asUser = TestAuth.mvcAs(context, user);
		equity = account(asAdmin, business, "3900", "EQUITY");
		revenue = account(asAdmin, business, "4000", "REVENUE");
	}

	@Test
	void anyMemberReadsTheDefaults() throws Exception {
		var year = LocalDate.now().getYear();
		for (var mvc : List.of(asAdmin, asUser)) {
			mvc.perform(get(settings))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.fiscalYearEndMonth").value(12))
				.andExpect(jsonPath("$.retainedEarningsAccount").isEmpty())
				.andExpect(jsonPath("$.lockedThrough").isEmpty())
				.andExpect(jsonPath("$.lockedThroughChangedAt").isEmpty())
				.andExpect(jsonPath("$.lockedThroughChangedBy").isEmpty())
				.andExpect(jsonPath("$.currentFiscalYear.start").value(year + "-01-01"))
				.andExpect(jsonPath("$.currentFiscalYear.end").value(year + "-12-31"));
		}
	}

	@Test
	void aBusinessAdminReplacesTheSettings() throws Exception {
		var lock = LocalDate.now().minusDays(1);
		var before = Instant.now();

		putSettings(asAdmin, 6, equity, lock)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.fiscalYearEndMonth").value(6))
			.andExpect(jsonPath("$.retainedEarningsAccount.id").value(equity))
			.andExpect(jsonPath("$.retainedEarningsAccount.code").value("3900"))
			.andExpect(jsonPath("$.retainedEarningsAccount.name").value("Account 3900"))
			.andExpect(jsonPath("$.lockedThrough").value(lock.toString()))
			.andExpect(jsonPath("$.lockedThroughChangedBy.id").value(admin))
			.andExpect(jsonPath("$.lockedThroughChangedBy.displayName").value("Test business admin"))
			.andExpect(jsonPath("$.currentFiscalYear.end").value(endsInJune()));

		var changedAt = Instant.parse(read(asUser, "$.lockedThroughChangedAt"));
		assertThat(changedAt).isBetween(before.minusSeconds(1), Instant.now().plusSeconds(1));

		// Today is allowed; so is clearing everything but the month.
		putSettings(asAdmin, 12, null, LocalDate.now()).andExpect(status().isOk());
		putSettings(asAdmin, 12, null, null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.retainedEarningsAccount").isEmpty())
			.andExpect(jsonPath("$.lockedThrough").isEmpty());
	}

	@Test
	void theLockDateChangeIsRecordedOnlyWhenTheLockDateChanges() throws Exception {
		long otherAdmin = TestAuth.createUser(jdbc, "other-admin", false);
		TestBusinesses.addMember(jdbc, business, otherAdmin, MembershipRole.BUSINESS_ADMIN);
		var asOtherAdmin = TestAuth.mvcAs(context, otherAdmin);
		var lock = LocalDate.of(2025, 12, 31);

		putSettings(asAdmin, 12, null, lock).andExpect(status().isOk());
		var firstChange = read(asAdmin, "$.lockedThroughChangedAt");

		// Another admin changes the month and account but not the lock date: still the first change.
		putSettings(asOtherAdmin, 3, equity, lock)
			.andExpect(jsonPath("$.lockedThroughChangedBy.id").value(admin))
			.andExpect(jsonPath("$.lockedThroughChangedAt").value(firstChange));

		// Moving it back (reopening a period) is allowed and recorded.
		putSettings(asOtherAdmin, 3, equity, lock.minusMonths(6))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.lockedThrough").value("2025-06-30"))
			.andExpect(jsonPath("$.lockedThroughChangedBy.id").value(otherAdmin));
		assertThat(read(asAdmin, "$.lockedThroughChangedAt")).isNotEqualTo(firstChange);

		// Clearing it is a change too.
		putSettings(asAdmin, 3, equity, null).andExpect(jsonPath("$.lockedThroughChangedBy.id").value(admin));
	}

	@Test
	void theMonthMustBeOneToTwelve() throws Exception {
		for (var month : List.of("0", "13", "null")) {
			asAdmin.perform(put(settings).contentType(MediaType.APPLICATION_JSON)
				.content("{\"fiscalYearEndMonth\": %s}".formatted(month)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("fiscalYearEndMonth"));
		}
	}

	@Test
	void theRetainedEarningsAccountMustBeAnEquityAccountOfThisBusiness() throws Exception {
		putSettings(asAdmin, 12, revenue, null)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "retained-earnings-not-equity"));
		putSettings(asAdmin, 12, Long.MAX_VALUE, null)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "unknown-account"));

		// Another business's equity account is reported exactly like an unknown one.
		long other = TestBusinesses.create(jdbc);
		long otherEquity = account(TestAuth.mvcAs(context, TestBusinesses.adminOf(jdbc, other)), other, "3900", "EQUITY");
		putSettings(asAdmin, 12, otherEquity, null)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "unknown-account"));

		asAdmin.perform(get(settings)).andExpect(jsonPath("$.retainedEarningsAccount").isEmpty());
	}

	@Test
	void theLockDateCannotBeInTheFuture() throws Exception {
		putSettings(asAdmin, 12, null, LocalDate.now().plusDays(1))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "lock-date-in-future"));
		asAdmin.perform(get(settings)).andExpect(jsonPath("$.lockedThrough").isEmpty());
	}

	@Test
	void aUserWhoIsNotABusinessAdminCannotChangeTheSettings() throws Exception {
		putSettings(asUser, 6, equity, null)
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "business-admin-required"));
		asUser.perform(get(settings)).andExpect(jsonPath("$.fiscalYearEndMonth").value(12));
	}

	@Test
	void theRetainedEarningsAccountMustStayEquity() throws Exception {
		putSettings(asAdmin, 12, equity, null).andExpect(status().isOk());
		var accounts = TestBusinesses.path(business) + "/accounts/";

		asAdmin.perform(put(accounts + equity).contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\": \"3900\", \"name\": \"Renamed\", \"type\": \"REVENUE\"}"))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.type").value(PROBLEMS + "retained-earnings-not-equity"));
		// Renaming is fine, and once another account is chosen the old one may change type.
		asAdmin.perform(put(accounts + equity).contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\": \"3900\", \"name\": \"Renamed\", \"type\": \"EQUITY\"}"))
			.andExpect(status().isOk());
		putSettings(asAdmin, 12, null, null).andExpect(status().isOk());
		asAdmin.perform(put(accounts + equity).contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\": \"3900\", \"name\": \"Renamed\", \"type\": \"REVENUE\"}"))
			.andExpect(status().isOk());
	}

	@Test
	void theDatabaseKeepsTheRetainedEarningsAccountEquityEvenForTheOwner() {
		jdbc.update("UPDATE business SET retained_earnings_account_id = ? WHERE id = ?", equity, business);

		assertThatThrownBy(() -> TestBusinesses.asOwner(db,
				owner -> owner.update("UPDATE business SET retained_earnings_account_id = ? WHERE id = ?", revenue,
						business)))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("not EQUITY");
		assertThatThrownBy(() -> TestBusinesses.asOwner(db,
				owner -> owner.update("UPDATE account SET type = 'REVENUE' WHERE id = ?", equity)))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("must stay EQUITY");

		// R10-style composite foreign key: another business's account can't be chosen.
		long other = TestBusinesses.create(jdbc);
		long otherEquity = TestBusinesses.asOwner(db, owner -> owner.queryForObject(
				"INSERT INTO account (business_id, code, name, type) VALUES (?, '3900', 'RE', 'EQUITY') RETURNING id",
				Long.class, other));
		assertThatThrownBy(() -> TestBusinesses.asOwner(db,
				owner -> owner.update("UPDATE business SET retained_earnings_account_id = ? WHERE id = ?", otherEquity,
						business)))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("business_retained_earnings_same_business");
	}

	// --- helpers -----------------------------------------------------------------------------------------------------

	private ResultActions putSettings(MockMvc mvc, int month, Long accountId, LocalDate lockedThrough)
			throws Exception {
		return mvc.perform(put(settings).contentType(MediaType.APPLICATION_JSON)
			.content("{\"fiscalYearEndMonth\": %d, \"retainedEarningsAccountId\": %s, \"lockedThrough\": %s}"
				.formatted(month, accountId, lockedThrough == null ? "null" : "\"" + lockedThrough + "\"")));
	}

	private String read(MockMvc mvc, String path) throws Exception {
		return JsonPath.read(mvc.perform(get(settings)).andReturn().getResponse().getContentAsString(), path);
	}

	private static String endsInJune() {
		var today = LocalDate.now();
		var year = today.getMonthValue() <= 6 ? today.getYear() : today.getYear() + 1;
		return year + "-06-30";
	}

	private static long account(MockMvc mvc, long business, String code, String type) throws Exception {
		var json = mvc.perform(post(TestBusinesses.path(business) + "/accounts").contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\": \"%s\", \"name\": \"Account %s\", \"type\": \"%s\"}".formatted(code, code, type)))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(json, "$.id")).longValue();
	}

}
