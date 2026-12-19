package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.model.Role;

/** What {@code scripts/start-mocked-app-for-agents} tells its user once the app answers. */
class MockedAppTest {

	@Test
	void theStartedLinesNameTheAppTheMockItsRequestLogAndTheFileToSourceButNoPassword() {
		assertThat(MockedApp.startedLines("http://localhost:41001", "http://localhost:41002",
				Path.of("/tmp/mocked-app/platform-requests.log"), Path.of("/tmp/mocked-app/sign-in.env"),
				List.of("HARVESTER_FIRST_ADMIN_EMAIL", "HARVESTER_FIRST_ADMIN_USERNAME",
						"HARVESTER_FIRST_ADMIN_PASSWORD")))
				.containsExactly("App: http://localhost:41001",
						"Platform APIs: mock at http://localhost:41002",
						"Platform API requests: /tmp/mocked-app/platform-requests.log",
						"Sign-in: source /tmp/mocked-app/sign-in.env"
								+ " (HARVESTER_FIRST_ADMIN_EMAIL, _USERNAME and _PASSWORD)",
						"Running until stopped (Ctrl+C).");
	}

	@Test
	void withTheSeedTheSignInLineNamesEveryAccountsVariables() {
		assertThat(MockedApp.startedLines("http://localhost:41001", "http://localhost:41002",
				Path.of("/tmp/mocked-app/platform-requests.log"), Path.of("/tmp/mocked-app/sign-in.env"),
				List.of("HARVESTER_FIRST_ADMIN_EMAIL", "HARVESTER_FIRST_ADMIN_USERNAME",
						"HARVESTER_FIRST_ADMIN_PASSWORD", "HARVESTER_VIEWER_EMAIL", "HARVESTER_VIEWER_USERNAME",
						"HARVESTER_VIEWER_PASSWORD", "HARVESTER_OPERATOR_EMAIL", "HARVESTER_OPERATOR_USERNAME",
						"HARVESTER_OPERATOR_PASSWORD")))
				.contains("Sign-in: source /tmp/mocked-app/sign-in.env"
						+ " (HARVESTER_FIRST_ADMIN_EMAIL, _USERNAME and _PASSWORD;"
						+ " HARVESTER_VIEWER_EMAIL, _USERNAME and _PASSWORD;"
						+ " HARVESTER_OPERATOR_EMAIL, _USERNAME and _PASSWORD)");
	}

	@Test
	void eachAccountBecomesSignInVariablesTheFirstAdminsNamedAsTheAppReadsThem() {
		Map<Role, SmokeSeed.Account> accounts = new LinkedHashMap<>();
		accounts.put(Role.ADMIN, new SmokeSeed.Account("admin@harvester.test", "admin.name", "pw-a"));
		accounts.put(Role.VIEWER, new SmokeSeed.Account("viewer@harvester.test", "viewer.name", "pw-v"));
		accounts.put(Role.OPERATOR, new SmokeSeed.Account("operator@harvester.test", "operator.name", "pw-o"));

		assertThat(MockedApp.signInVariables(accounts)).containsExactly(
				Map.entry("HARVESTER_FIRST_ADMIN_EMAIL", "admin@harvester.test"),
				Map.entry("HARVESTER_FIRST_ADMIN_USERNAME", "admin.name"),
				Map.entry("HARVESTER_FIRST_ADMIN_PASSWORD", "pw-a"),
				Map.entry("HARVESTER_VIEWER_EMAIL", "viewer@harvester.test"),
				Map.entry("HARVESTER_VIEWER_USERNAME", "viewer.name"),
				Map.entry("HARVESTER_VIEWER_PASSWORD", "pw-v"),
				Map.entry("HARVESTER_OPERATOR_EMAIL", "operator@harvester.test"),
				Map.entry("HARVESTER_OPERATOR_USERNAME", "operator.name"),
				Map.entry("HARVESTER_OPERATOR_PASSWORD", "pw-o"));
	}

	@Test
	void theArgumentsAreTheJarTheConfigAndTheWorkFolderWithSeedOptionallyFirst() {
		assertThat(MockedApp.Arguments.parse(new String[] {"app.jar", "application-test.yml", "run"}))
				.contains(new MockedApp.Arguments(Path.of("app.jar"), Path.of("application-test.yml"), Path.of("run"),
						false));
		assertThat(MockedApp.Arguments.parse(new String[] {"--seed", "app.jar", "application-test.yml", "run"}))
				.contains(new MockedApp.Arguments(Path.of("app.jar"), Path.of("application-test.yml"), Path.of("run"),
						true));
	}

	@Test
	void anyOtherArgumentsAreRefused() {
		assertThat(MockedApp.Arguments.parse(new String[] {"app.jar", "application-test.yml"})).isEmpty();
		assertThat(MockedApp.Arguments.parse(new String[] {"--seeds", "app.jar", "application-test.yml", "run"}))
				.isEmpty();
		assertThat(MockedApp.Arguments.parse(new String[] {"app.jar", "application-test.yml", "run", "--seed"}))
				.isEmpty();
	}
}
