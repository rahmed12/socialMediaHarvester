package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** Email and password are optional, but a supplied email must be an email; the startup timeout is required. */
class FirstAdminPropertiesTest {

	private static final String EMAIL = FirstAdminProperties.PREFIX + ".email";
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
