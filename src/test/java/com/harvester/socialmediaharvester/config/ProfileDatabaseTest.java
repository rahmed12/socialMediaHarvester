package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.DefaultResourceLoader;

import com.harvester.socialmediaharvester.support.ThrowawayPostgres;

/** Each profile points both database connections at its own database; tests at their test JVM's own server. */
class ProfileDatabaseTest {

	@ParameterizedTest
	@CsvSource({
			"local, harvester_dev",
			"dev,   harvester_dev",
			"prod,  harvester_prod" })
	void profileUsesItsDatabaseForR2dbcAndFlyway(String profile, String database) {
		StandardEnvironment environment = environmentFor(profile);

		assertThat(environment.getProperty("spring.r2dbc.url"))
				.isEqualTo("r2dbc:postgresql://host.docker.internal:35432/" + database);
		assertThat(environment.getProperty("spring.flyway.url"))
				.isEqualTo("jdbc:postgresql://host.docker.internal:35432/" + database);
	}

	@Test
	void theTestProfileUsesHarvesterTestOnThisTestJvmsOwnServer() {
		StandardEnvironment environment = environmentFor("test");
		ThrowawayPostgres server = ThrowawayPostgres.thisJvm();

		assertThat(environment.getProperty("spring.r2dbc.url"))
				.isEqualTo("r2dbc:postgresql://127.0.0.1:" + server.port() + "/harvester_test");
		assertThat(environment.getProperty("spring.flyway.url"))
				.isEqualTo("jdbc:postgresql://127.0.0.1:" + server.port() + "/harvester_test");
	}

	@Test
	void theTestProfileSignsInAsTheServersOwnUser() {
		StandardEnvironment environment = environmentFor("test");

		assertThat(environment.getProperty("spring.r2dbc.username")).isEqualTo("postgres");
		assertThat(environment.getProperty("spring.flyway.user")).isEqualTo("postgres");
	}

	@ParameterizedTest
	@CsvSource({
			"local, DEV",
			"dev,   DEV",
			"prod,  PROD" })
	void bothConnectionsLogInWithTheProfilesOwnVariables(String profile, String login) {
		StandardEnvironment environment = environmentFor(profile);
		String user = "DB_USER_HARVEST_" + login;
		String password = "DB_PASSWORD_HARVEST_" + login;

		// Compared as booleans so a failure never prints a credential.
		assertThat(sameAsVariable(environment, "spring.r2dbc.username", user)).isTrue();
		assertThat(sameAsVariable(environment, "spring.flyway.user", user)).isTrue();
		// Both connections take the password from here (DatabaseLoginConfig, DatabasePasswordTest).
		assertThat(sameAsVariable(environment, DatabaseProperties.PREFIX + ".password", password)).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "local", "dev", "prod" })
	void flywayCleanIsDisabledOutsideTest(String profile) {
		assertThat(environmentFor(profile).getProperty("spring.flyway.clean-disabled")).isEqualTo("true");
	}

	private static boolean sameAsVariable(StandardEnvironment environment, String property, String variable) {
		String value = environment.getProperty(property);
		return value != null && value.equals(System.getenv(variable));
	}

	private static StandardEnvironment environmentFor(String profile) {
		StandardEnvironment environment = new StandardEnvironment();
		ConfigDataEnvironmentPostProcessor.applyTo(environment, new DefaultResourceLoader(),
				new DefaultBootstrapContext(), profile);
		return environment;
	}
}
