package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.exception.ApiProblems;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.model.UserAccount;
import com.harvester.socialmediaharvester.service.UserAccountService;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.FrontendPage;
import com.harvester.socialmediaharvester.support.SignIn;

/** Role checks happen on the server, whatever the UI shows. */
@AppTest
class RoleAccessTest {

	private static final String PASSWORD = "role-access-password";

	@Autowired
	SignIn signIn;

	@Autowired
	UserAccountService accounts;

	@ParameterizedTest
	@EnumSource(value = Role.class, names = { "VIEWER", "OPERATOR" })
	void onlyAdminsUseTheUsersApi(Role role) {
		WebTestClient member = signedInAs(role).mutateWith(csrf());

		member.get().uri("/api/users").exchange()
				.expectStatus().isForbidden()
				.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
				.expectBody().jsonPath("$.detail").isEqualTo("Not available to your role");
		member.post().uri("/api/users").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("email", "sneaky@harvester.test", "username", "sneaky", "temporaryPassword", PASSWORD,
						"role", "ADMIN"))
				.exchange()
				.expectStatus().isForbidden();
		member.post().uri("/api/users/{id}/disable", 1).exchange()
				.expectStatus().isForbidden();
	}

	@ParameterizedTest
	@EnumSource(Role.class)
	void everyRoleSeesWhoIsSignedIn(Role role) {
		signedInAs(role).get().uri("/api/me").exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.role").isEqualTo(role.name());
	}

	@Test
	void eachRoleIsToldItsPermissions() {
		List<String> viewer = List.of("READ_DATA");
		List<String> operator = List.of("READ_DATA", "WORK_ALERTS", "SEE_RATE_LIMITS", "SEE_COLLECTION_RUNS",
				"START_RUNS");
		List<String> admin = List.of("READ_DATA", "WORK_ALERTS", "SEE_RATE_LIMITS", "SEE_COLLECTION_RUNS",
				"START_RUNS", "MANAGE_BRANDS_AND_HANDLES", "MANAGE_AUTHORIZATIONS", "MANAGE_PURGES", "MANAGE_USERS",
				"SEE_RAW_PAYLOADS", "USE_ACTUATOR");

		signedInAs(Role.VIEWER).get().uri("/api/me").exchange()
				.expectBody().jsonPath("$.permissions").isEqualTo(viewer);
		signedInAs(Role.OPERATOR).get().uri("/api/me").exchange()
				.expectBody().jsonPath("$.permissions").isEqualTo(operator);
		signIn.asFirstAdmin().get().uri("/api/me").exchange()
				.expectBody().jsonPath("$.permissions").isEqualTo(admin);
	}

	@ParameterizedTest
	@EnumSource(Role.class)
	void everyRoleGetsTheUsersPageWhichAsksTheApiWhatToShow(Role role) {
		signedInAs(role).get().uri("/users").accept(MediaType.TEXT_HTML).exchange()
				.expectStatus().isOk()
				.expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
				.expectBody(String.class).value(page -> assertThat(page)
						.contains(FrontendPage.ROOT));
	}

	@ParameterizedTest
	@ValueSource(strings = { "/actuator", "/actuator/env", "/actuator/configprops", "/actuator/info" })
	void actuatorBeyondHealthIsAdminOnly(String path) {
		signedInAs(Role.OPERATOR).get().uri(path).exchange()
				.expectStatus().isForbidden()
				.expectBody().jsonPath("$.detail").isEqualTo(ApiProblems.NOT_AVAILABLE_TO_YOUR_ROLE);
		signIn.asFirstAdmin().get().uri(path).exchange()
				.expectStatus().isOk();
	}

	// Log levels are changed by sysadmins or devs through the environment or config (LOGGING_LEVEL_*), not over HTTP.
	@Test
	void noOneChangesLogLevelsOverHttp() {
		WebTestClient admin = signIn.asFirstAdmin();
		admin.get().uri("/actuator/loggers").exchange()
				.expectStatus().isNotFound();
		admin.mutateWith(csrf()).post().uri("/actuator/loggers/com.harvester.socialmediaharvester")
				.contentType(MediaType.APPLICATION_JSON).bodyValue(Map.of("configuredLevel", "TRACE"))
				.exchange()
				.expectStatus().isNotFound();
		admin.get().uri("/actuator").exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$._links.loggers").doesNotExist();
	}

	@Test
	void aRoleChangeAppliesToSessionsAlreadyOpen() {
		UserAccount other = create("demoted.admin@harvester.test", Role.ADMIN);
		WebTestClient demoted = signIn.as(other.email(), PASSWORD);
		demoted.get().uri("/api/users").exchange().expectStatus().isOk();

		signIn.asFirstAdmin().mutateWith(csrf())
				.put().uri("/api/users/{id}/role", other.id()).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("role", "VIEWER"))
				.exchange()
				.expectStatus().isOk();

		demoted.get().uri("/api/users").exchange().expectStatus().isForbidden();
		demoted.get().uri("/api/me").exchange().expectBody().jsonPath("$.role").isEqualTo("VIEWER");
	}

	@Test
	void aDisabledAdminStillSignedInCanNoLongerUseTheApi() {
		UserAccount other = create("leaving.admin@harvester.test", Role.ADMIN);
		WebTestClient leaving = signIn.as(other.email(), PASSWORD);

		signIn.asFirstAdmin().mutateWith(csrf())
				.post().uri("/api/users/{id}/disable", other.id()).exchange()
				.expectStatus().isOk();

		leaving.get().uri("/api/users").exchange()
				.expectStatus().isUnauthorized()
				.expectBody().jsonPath("$.detail").isEqualTo(ApiProblems.SIGN_IN);
	}

	private WebTestClient signedInAs(Role role) {
		if (role == Role.ADMIN) {
			return signIn.asFirstAdmin();
		}
		String email = role.name().toLowerCase() + "@harvester.test";
		create(email, role);
		return signIn.as(email, PASSWORD);
	}

	/** Setup: an account with {@link #PASSWORD}, made through the user-account module. */
	private UserAccount create(String email, Role role) {
		return accounts.create(email, email.substring(0, email.indexOf('@')), PASSWORD, role).block();
	}
}
