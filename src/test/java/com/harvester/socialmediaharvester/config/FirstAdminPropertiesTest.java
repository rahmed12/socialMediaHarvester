package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** Email and password are optional, but a supplied email must be an email; the startup timeout is required. */
class FirstAdminPropertiesTest {

	private static final String EMAIL = FirstAdminProperties.PREFIX + ".email";
	private static final String STARTUP_TIMEOUT = FirstAdminProperties.PREFIX + ".startup-timeout";

	private final ApplicationContextRunner context = new ApplicationContextRunner()
			.withUserConfiguration(PropertiesOnly.class)
			.withPropertyValues(STARTUP_TIMEOUT + "=1m");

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
	void aMissingStartupTimeoutFailsStartup() {
		new ApplicationContextRunner().withUserConfiguration(PropertiesOnly.class)
				.run(started -> assertThat(started).getFailure().hasStackTraceContaining("startupTimeout"));
	}

	@Configuration(proxyBeanMethods = false)
	@EnableConfigurationProperties(FirstAdminProperties.class)
	static class PropertiesOnly {
	}
}
