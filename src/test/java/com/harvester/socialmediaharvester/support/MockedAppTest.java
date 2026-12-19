package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/** What {@code scripts/start-mocked-app-for-agents} tells its user once the app answers. */
class MockedAppTest {

	@Test
	void theStartedLinesNameTheAppTheMockAndTheFileToSourceButNoPassword() {
		assertThat(MockedApp.startedLines("http://localhost:41001", "http://localhost:41002",
				Path.of("/tmp/mocked-app/sign-in.env")))
				.containsExactly("App: http://localhost:41001",
						"Platform APIs: mock at http://localhost:41002",
						"Sign-in: source /tmp/mocked-app/sign-in.env"
								+ " (HARVESTER_FIRST_ADMIN_EMAIL, _USERNAME and _PASSWORD)",
						"Running until stopped (Ctrl+C).");
	}
}
