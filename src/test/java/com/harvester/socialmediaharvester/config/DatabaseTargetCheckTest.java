package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.DefaultResourceLoader;

import com.harvester.socialmediaharvester.SocialMediaHarvesterApplication;

/** The database a profile names cannot be overridden from outside its YAML file; startup stops before connecting. */
class DatabaseTargetCheckTest {

	private static final String DATABASE_NAME = DatabaseProperties.PREFIX + ".name";
	private static final String OTHER_DATABASE = "harvester_other";

	@ParameterizedTest
	@ValueSource(strings = { "local", "dev", "prod", "test" })
	void eachProfileChoosesItsDatabaseFromItsOwnYaml(String profile) {
		StandardEnvironment environment = new StandardEnvironment();
		ConfigDataEnvironmentPostProcessor.applyTo(environment, new DefaultResourceLoader(),
				new DefaultBootstrapContext(), profile);

		assertThatCode(() -> new DatabaseTargetCheck().postProcessEnvironment(environment, null))
				.doesNotThrowAnyException();
	}

	@Test
	void anEnvironmentVariableCannotOverrideTheDatabase() {
		Map<String, Object> variables = osEnvironment();
		variables.put("HARVESTER_DB_NAME", OTHER_DATABASE);

		assertThatThrownBy(() -> start(variables, Map.of()))
				.hasStackTraceContaining(overriddenMessage(DATABASE_NAME));
	}

	@Test
	void aSystemPropertyCannotOverrideTheDatabase() {
		assertThatThrownBy(() -> start(osEnvironment(), Map.of(DATABASE_NAME, OTHER_DATABASE)))
				.hasStackTraceContaining(overriddenMessage(DATABASE_NAME));
	}

	@ParameterizedTest
	@ValueSource(strings = { "host", "port", "name" })
	void aCommandLineArgumentCannotOverrideTheDatabase(String setting) {
		String key = DatabaseProperties.PREFIX + "." + setting;

		assertThatThrownBy(() -> start(osEnvironment(), Map.of(), "--" + key + "=1"))
				.hasStackTraceContaining(overriddenMessage(key));
	}

	@ParameterizedTest
	@ValueSource(strings = { "SPRING_R2DBC_URL", "SPRING_FLYWAY_URL" })
	void anEnvironmentVariableCannotOverrideAConnectionUrl(String variable) {
		Map<String, Object> variables = osEnvironment();
		variables.put(variable, "jdbc:postgresql://localhost:5432/" + OTHER_DATABASE);

		assertThatThrownBy(() -> start(variables, Map.of()))
				.hasStackTraceContaining("is set from somewhere other than");
	}

	private static String overriddenMessage(String key) {
		return key + " is set from somewhere other than application-test.yml";
	}

	private static Map<String, Object> osEnvironment() {
		return new HashMap<>(System.getenv());
	}

	private static void start(Map<String, Object> osEnvironment, Map<String, Object> systemProperties,
			String... args) {
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
				new MapPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, osEnvironment));
		environment.getPropertySources().replace(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME,
				new MapPropertySource(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME,
						new HashMap<>(systemProperties)));
		SpringApplication app = new SpringApplication(SocialMediaHarvesterApplication.class);
		app.setEnvironment(environment);
		app.setAdditionalProfiles("test");
		app.run(args).close();
	}
}
