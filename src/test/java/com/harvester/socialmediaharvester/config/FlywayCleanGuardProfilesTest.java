package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.util.StringUtils;

/** Clean stays allowed only when {@code test} is the one and only active profile and Flyway targets harvester_test. */
class FlywayCleanGuardProfilesTest {

	private static final String TEST_DATABASE_URL = "jdbc:postgresql://localhost:5432/harvester_test";

	@ParameterizedTest
	@ValueSource(strings = { "prod,test", "test,prod", "dev,test", "test,local", "dev", "prod", "local", "" })
	void cleanIsRefusedUnlessTestIsTheOnlyActiveProfile(String activeProfiles) {
		assertThat(cleanDisabledWith(activeProfiles, TEST_DATABASE_URL)).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "jdbc:postgresql://localhost:5432/harvester_dev",
			"jdbc:postgresql://localhost:5432/harvester_test_copy",
			"jdbc:postgresql://localhost:5432/harvester_dev?currentSchema=harvester_test", "" })
	void cleanIsRefusedInTheTestProfileWhenFlywayTargetsAnotherDatabase(String flywayUrl) {
		assertThat(cleanDisabledWith("test", flywayUrl)).isTrue();
	}

	@Test
	void cleanIsLeftAsConfiguredInTheTestProfileAgainstTheTestDatabase() {
		assertThat(cleanDisabledWith("test", TEST_DATABASE_URL)).isFalse();
		assertThat(cleanDisabledWith("test", TEST_DATABASE_URL + "?sslmode=disable")).isFalse();
	}

	private static boolean cleanDisabledWith(String activeProfiles, String flywayUrl) {
		MockEnvironment environment = new MockEnvironment().withProperty("spring.flyway.url", flywayUrl);
		environment.setActiveProfiles(StringUtils.commaDelimitedListToStringArray(activeProfiles));
		FluentConfiguration configuration = new FluentConfiguration().cleanDisabled(false);

		new FlywayCleanGuard(environment).customize(configuration);

		return configuration.isCleanDisabled();
	}
}
