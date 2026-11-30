package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import com.harvester.socialmediaharvester.SocialMediaHarvesterApplication;

/** Startup without the active profile's login variables stops before any connection, naming the variable. */
class DatabaseCredentialsTest {

	static final String NOT_THE_LOGIN = "not-the-harvest-login";

	@ParameterizedTest
	@ValueSource(strings = { "DB_USER_HARVEST_TEST", "DB_PASSWORD_HARVEST_TEST" })
	void startupFailsClearlyWhenAVariableIsMissing(String missing) {
		Map<String, Object> variables = osEnvironment();
		variables.remove(missing);

		assertThatThrownBy(() -> start(variables))
				.hasStackTraceContaining("Environment variable " + missing + " is not set. "
						+ "application-test.yml reads the database login from it");
	}

	@ParameterizedTest
	@ValueSource(strings = { "DB_USER_HARVEST_TEST", "DB_PASSWORD_HARVEST_TEST" })
	void startupFailsClearlyWhenAVariableIsBlank(String blank) {
		Map<String, Object> variables = osEnvironment();
		variables.put(blank, " ");

		assertThatThrownBy(() -> start(variables))
				.hasStackTraceContaining("Environment variable " + blank + " is not set");
	}

	@Test
	void theMessageNamesTheVariableButNoValues() {
		Map<String, Object> variables = osEnvironment();
		variables.put("DB_USER_HARVEST_TEST", NOT_THE_LOGIN);
		variables.remove("DB_PASSWORD_HARVEST_TEST");

		assertThatThrownBy(() -> start(variables))
				.hasStackTraceContaining("DB_PASSWORD_HARVEST_TEST")
				.satisfies(failure -> assertThat(stackTraceOf(failure).contains(NOT_THE_LOGIN))
						.as("the failure mentions a credential value")
						.isFalse());
	}

	private static String stackTraceOf(Throwable failure) {
		StringWriter out = new StringWriter();
		failure.printStackTrace(new PrintWriter(out));
		return out.toString();
	}

	private static Map<String, Object> osEnvironment() {
		Map<String, Object> variables = new HashMap<>(System.getenv());
		variables.remove("SPRING_PROFILES_ACTIVE");
		return variables;
	}

	private static void start(Map<String, Object> osEnvironment) {
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
				new MapPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, osEnvironment));
		environment.getPropertySources().replace(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME,
				new MapPropertySource(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME, new HashMap<>()));
		SpringApplication app = new SpringApplication(SocialMediaHarvesterApplication.class);
		app.setEnvironment(environment);
		app.setAdditionalProfiles("test");
		app.run().close();
	}
}
