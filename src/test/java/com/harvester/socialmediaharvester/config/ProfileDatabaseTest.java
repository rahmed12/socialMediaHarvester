package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.env.StandardEnvironment;

import com.harvester.socialmediaharvester.support.ProfileEnvironment;
import com.harvester.socialmediaharvester.support.ThrowawayPostgres;

/** Each profile points both database connections at its own database; tests at their test JVM's own server. */
class ProfileDatabaseTest {

	@ParameterizedTest
	@CsvSource({
			"local, harvester_dev",
			"dev,   harvester_dev",
			"prod,  harvester_prod" })
	void profileUsesItsDatabaseForR2dbcAndFlyway(String profile, String database) {
		StandardEnvironment environment = ProfileEnvironment.of(profile);

		assertThat(environment.getProperty("spring.r2dbc.url"))
				.isEqualTo("r2dbc:postgresql://host.docker.internal:35432/" + database);
		assertThat(environment.getProperty("spring.flyway.url"))
				.isEqualTo("jdbc:postgresql://host.docker.internal:35432/" + database);
	}

	@Test
	void theTestProfileUsesHarvesterTestOnThisTestJvmsOwnServer() {
		StandardEnvironment environment = ProfileEnvironment.of("test");
		ThrowawayPostgres server = ThrowawayPostgres.thisJvm();

		assertThat(environment.getProperty("spring.r2dbc.url"))
				.isEqualTo("r2dbc:postgresql://" + server.host() + ":" + server.port() + "/harvester_test");
		assertThat(environment.getProperty("spring.flyway.url"))
				.isEqualTo("jdbc:postgresql://" + server.host() + ":" + server.port() + "/harvester_test");
	}

	@ParameterizedTest
	@CsvSource({
			"local, DEV",
			"dev,   DEV",
			"prod,  PROD",
			"test,  TEST" })
	void bothConnectionsLogInWithTheProfilesOwnVariables(String profile, String login) {
		StandardEnvironment environment = ProfileEnvironment.of(profile);
		String user = "DB_USER_HARVEST_" + login;
		String password = "DB_PASSWORD_HARVEST_" + login;

		// Compared as booleans so a failure never prints a credential.
		assertThat(sameAsVariable(environment, "spring.r2dbc.username", user)).isTrue();
		assertThat(sameAsVariable(environment, "spring.flyway.user", user)).isTrue();
		// Both connections take the password from here (DatabasePasswordConfig, DatabasePasswordTest).
		assertThat(sameAsVariable(environment, DatabaseProperties.PREFIX + ".password", password)).isTrue();
	}

	@Test
	void hostAndPortVariablesOverrideTheLocalProfilesHostAndPort() {
		StandardEnvironment environment = ProfileEnvironment.of("local",
				Map.of("HARVESTER_DB_HOST", "127.0.0.1", "HARVESTER_DB_PORT", "45432"));

		assertThat(environment.getProperty("spring.r2dbc.url"))
				.isEqualTo("r2dbc:postgresql://127.0.0.1:45432/harvester_dev");
		assertThat(environment.getProperty("spring.flyway.url"))
				.isEqualTo("jdbc:postgresql://127.0.0.1:45432/harvester_dev");
	}

	@ParameterizedTest
	@ValueSource(strings = { "local", "dev", "prod" })
	void flywayCleanIsDisabledOutsideTest(String profile) {
		assertThat(ProfileEnvironment.of(profile).getProperty("spring.flyway.clean-disabled")).isEqualTo("true");
	}

	private static boolean sameAsVariable(StandardEnvironment environment, String property, String variable) {
		String value = environment.getProperty(property);
		return value != null && value.equals(System.getenv(variable));
	}
}
