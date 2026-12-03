package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.util.StringUtils;

/**
 * Clean stays allowed only when {@code test} is the one and only active profile and Flyway targets only a test run's
 * own schema in harvester_test.
 */
class FlywayCleanGuardProfilesTest {

	private static final String TEST_DATABASE_URL = "jdbc:postgresql://localhost:5432/harvester_test";
	private static final String RUN_SCHEMA = "test_0123456789ab";
	private static final String OTHER_RUN_SCHEMA = "test_ba9876543210";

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

	@ParameterizedTest
	@ValueSource(strings = { "", "public", "test_0123456789ab,public", "harvester", "test_", "TEST_0123456789ab" })
	void cleanIsRefusedInTheTestProfileUnlessFlywayTargetsOnlyTestRunSchemas(String schemas) {
		assertThat(cleanDisabledWith("test", TEST_DATABASE_URL, schemas, null)).isTrue();
	}

	@Test
	void cleanIsRefusedInTheTestProfileWhenFlywaysDefaultSchemaIsNotATestRunSchema() {
		assertThat(cleanDisabledWith("test", TEST_DATABASE_URL, RUN_SCHEMA, "public")).isTrue();
	}

	@Test
	void cleanIsRefusedInTheTestProfileWhenFlywayTargetsAnotherRunsSchema() {
		assertThat(cleanDisabledWith("test", TEST_DATABASE_URL, OTHER_RUN_SCHEMA, null)).isTrue();
		assertThat(cleanDisabledWith("test", TEST_DATABASE_URL, RUN_SCHEMA + "," + OTHER_RUN_SCHEMA, null)).isTrue();
		assertThat(cleanDisabledWith("test", TEST_DATABASE_URL, RUN_SCHEMA, OTHER_RUN_SCHEMA)).isTrue();
	}

	@Test
	void cleanIsRefusedInTheTestProfileWhenThisRunsSchemaIsUnknown() {
		assertThat(cleanDisabledWith("test", TEST_DATABASE_URL, RUN_SCHEMA, null, null)).isTrue();
		assertThat(cleanDisabledWith("test", TEST_DATABASE_URL, "public", null, "public")).isTrue();
	}

	@Test
	void cleanIsLeftAsConfiguredInTheTestProfileAgainstATestRunSchemaOfTheTestDatabase() {
		assertThat(cleanDisabledWith("test", TEST_DATABASE_URL)).isFalse();
		assertThat(cleanDisabledWith("test", TEST_DATABASE_URL + "?sslmode=disable")).isFalse();
		assertThat(cleanDisabledWith("test", TEST_DATABASE_URL, RUN_SCHEMA, RUN_SCHEMA)).isFalse();
	}

	private static boolean cleanDisabledWith(String activeProfiles, String flywayUrl) {
		return cleanDisabledWith(activeProfiles, flywayUrl, RUN_SCHEMA, null);
	}

	private static boolean cleanDisabledWith(String activeProfiles, String flywayUrl, String schemas,
			String defaultSchema) {
		return cleanDisabledWith(activeProfiles, flywayUrl, schemas, defaultSchema, RUN_SCHEMA);
	}

	private static boolean cleanDisabledWith(String activeProfiles, String flywayUrl, String schemas,
			String defaultSchema, String thisRunsSchema) {
		MockEnvironment environment = new MockEnvironment().withProperty("spring.flyway.url", flywayUrl);
		if (thisRunsSchema != null) {
			environment.setProperty(TestRunSchemaName.PROPERTY, thisRunsSchema);
		}
		environment.setActiveProfiles(StringUtils.commaDelimitedListToStringArray(activeProfiles));
		FluentConfiguration configuration = new FluentConfiguration().cleanDisabled(false)
				.schemas(StringUtils.commaDelimitedListToStringArray(schemas))
				.defaultSchema(defaultSchema);

		new FlywayCleanGuard(environment).customize(configuration);

		return configuration.isCleanDisabled();
	}
}
