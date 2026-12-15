package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/**
 * Email, username and password are optional, but a supplied email must be an email and a supplied username a username;
 * the startup timeout is required.
 */
class FirstAdminPropertiesTest {

	private static final String EMAIL = FirstAdminProperties.PREFIX + ".email";
	private static final String USERNAME = FirstAdminProperties.PREFIX + ".username";
	private static final String PASSWORD = FirstAdminProperties.PREFIX + ".password";
	private static final String STARTUP_TIMEOUT = FirstAdminProperties.PREFIX + ".startup-timeout-minutes";

	private final ApplicationContextRunner context = new ApplicationContextRunner()
			.withUserConfiguration(PropertiesOnly.class)
			.withPropertyValues(STARTUP_TIMEOUT + "=1");

	@Test
	void absentEmailAndPasswordAreAccepted() {
		context.run(started -> assertThat(started).hasNotFailed());
	}

	@Test
	void aWellFormedEmailIsAccepted() {
		context.withPropertyValues(EMAIL + "=admin@example.com")
				.run(started -> assertThat(started).hasNotFailed());
	}

	@Test
	void aMalformedEmailFailsStartup() {
		context.withPropertyValues(EMAIL + "=not-an-email")
				.run(started -> assertThat(started).getFailure().hasStackTraceContaining(EMAIL));
	}

	@Test
	void aValidUsernameIsAccepted() {
		context.withPropertyValues(USERNAME + "=first.admin")
				.run(started -> assertThat(started).hasNotFailed());
	}

	@ParameterizedTest
	@ValueSource(strings = { "first.admin@harvester.test", "first admin", "a-username-longer-than-thirty-chars" })
	void anInvalidUsernameFailsStartupNamingItsVariable(String username) {
		context.withPropertyValues(USERNAME + "=" + username)
				.run(started -> assertThat(started).getFailure()
						.hasStackTraceContaining(USERNAME)
						.hasStackTraceContaining("HARVESTER_FIRST_ADMIN_USERNAME")
						.hasStackTraceContaining("1 to 30 letters, digits, \".\", \"-\" or \"_\""));
	}

	@Test
	void thePasswordIsBoundAsASecretAndNeverPrinted() {
		String password = "first-admin-password-value";
		context.withPropertyValues(PASSWORD + "=" + password).run(started -> {
			FirstAdminProperties properties = started.getBean(FirstAdminProperties.class);
			assertThat(password.equals(properties.password().reveal())).isTrue();
			assertThat(properties.toString().contains(password)).isFalse();
		});
	}

	@Test
	void aMissingStartupTimeoutFailsStartup() {
		new ApplicationContextRunner().withUserConfiguration(PropertiesOnly.class)
				.run(started -> assertThat(started).getFailure().hasStackTraceContaining("startupTimeoutMinutes"));
	}

	@Configuration(proxyBeanMethods = false)
	@EnableConfigurationProperties(FirstAdminProperties.class)
	static class PropertiesOnly {
	}
}
