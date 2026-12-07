package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URL;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.ResourceLoader;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.env.MockPropertySource;

/**
 * The single active profile is resolved, or startup stops at the first problem with today's message.
 * Called directly with a mock environment: no application boot.
 */
class EnvironmentProfileTest {

	private static final String CHOICES = "local, dev or prod (tests use the test profile)";
	private static final String NOT_THE_LOGIN = "not-the-harvest-login";

	// Written out on purpose: these are the names documented for SPRING_PROFILES_ACTIVE.
	@Test
	void theProfileNamesPeopleTypeAreUnchanged() {
		List<String> names = Arrays.stream(EnvironmentProfile.values())
				.map(EnvironmentProfile::profileName)
				.toList();

		assertThat(names).containsExactly("local", "dev", "prod", "test");
	}

	@Test
	void noProfileIsRefused() {
		assertThatThrownBy(() -> check(wellFormedSetup()))
				.hasMessage("No Spring profile is active. Set SPRING_PROFILES_ACTIVE to " + CHOICES
						+ " before starting the app.");
	}

	@Test
	void anUnknownProfileIsRefused() {
		assertThatThrownBy(() -> check(wellFormedSetup(), "staging"))
				.hasMessage("Unknown Spring profile [staging]. Set SPRING_PROFILES_ACTIVE to " + CHOICES + ".");
	}

	@Test
	void anUnknownProfileBesideAKnownOneIsRefused() {
		assertThatThrownBy(() -> check(wellFormedSetup(), "local", "foo"))
				.hasMessage("Unknown Spring profile [foo]. Set SPRING_PROFILES_ACTIVE to " + CHOICES + ".");
	}

	@Test
	void twoProfilesAreRefused() {
		assertThatThrownBy(() -> check(wellFormedSetup(), "dev", "prod"))
				.hasMessage("Only one environment profile may be active, but [dev, prod] are. "
						+ "Set SPRING_PROFILES_ACTIVE to one of " + CHOICES + ".");
	}

	// The packaged app has no application-test.yml: it lives in src/test/resources.
	@Test
	void theTestProfileOutsideTheTestsIsRefused() {
		ClassLoader withoutTestConfig = new ClassLoader(EnvironmentProfileTest.class.getClassLoader()) {
			@Override
			public URL getResource(String name) {
				return name.endsWith("application-test.yml") ? null : super.getResource(name);
			}
		};
		MockEnvironment environment = wellFormedSetup();
		environment.setActiveProfiles("test");

		assertThatThrownBy(() -> EnvironmentProfile.checkActive(environment, new DefaultResourceLoader(withoutTestConfig)))
				.hasMessage("Profile [test] has no application-test.yml in this build, so nothing names its database. "
						+ "Set SPRING_PROFILES_ACTIVE to " + CHOICES + ".");
	}

	@ParameterizedTest
	@ValueSource(strings = { "host", "port", "name" })
	void aMissingDatabaseSettingIsRefused(String setting) {
		MockEnvironment environment = withoutProperty(wellFormedSetup(), "harvester.db." + setting);

		assertThatThrownBy(() -> check(environment, "dev"))
				.hasMessage("application-dev.yml does not set a valid harvester.db." + setting
						+ ", so the app has no database to connect to.");
	}

	@ParameterizedTest
	@ValueSource(strings = { "host", "port", "name" })
	void aBlankDatabaseSettingIsRefused(String setting) {
		MockEnvironment environment = wellFormedSetup().withProperty("harvester.db." + setting, " ");

		assertThatThrownBy(() -> check(environment, "dev"))
				.hasMessage("application-dev.yml does not set a valid harvester.db." + setting
						+ ", so the app has no database to connect to.");
	}

	@Test
	void aPortThatIsNotANumberIsRefused() {
		MockEnvironment environment = wellFormedSetup().withProperty("harvester.db.port", "five-four-three-two");

		assertThatThrownBy(() -> check(environment, "dev"))
				.hasMessage("application-dev.yml does not set a valid harvester.db.port"
						+ ", so the app has no database to connect to.");
	}

	@ParameterizedTest
	@ValueSource(strings = { "DB_USER_HARVEST_DEV", "DB_PASSWORD_HARVEST_DEV" })
	void aMissingLoginVariableIsRefused(String missing) {
		MockEnvironment environment = withoutProperty(wellFormedSetup(), missing);

		assertThatThrownBy(() -> check(environment, "dev"))
				.hasMessage("Environment variable " + missing + " is not set. "
						+ "application-dev.yml reads the database login from it; set it before starting the app.");
	}

	@ParameterizedTest
	@ValueSource(strings = { "DB_USER_HARVEST_DEV", "DB_PASSWORD_HARVEST_DEV" })
	void aBlankLoginVariableIsRefused(String blank) {
		MockEnvironment environment = wellFormedSetup().withProperty(blank, " ");

		assertThatThrownBy(() -> check(environment, "dev"))
				.hasMessage("Environment variable " + blank + " is not set. "
						+ "application-dev.yml reads the database login from it; set it before starting the app.");
	}

	@Test
	void aProfileFileWithoutALoginIsRefused() {
		MockEnvironment environment = withoutProperty(wellFormedSetup(), "harvester.db.password");

		assertThatThrownBy(() -> check(environment, "dev"))
				.hasMessage("application-dev.yml does not set harvester.db.password, "
						+ "so the app has no database login.");
	}

	@Test
	void theMessageNamesTheVariableButNoValues() {
		MockEnvironment environment = withoutProperty(wellFormedSetup(), "DB_PASSWORD_HARVEST_DEV")
				.withProperty("DB_USER_HARVEST_DEV", NOT_THE_LOGIN);

		assertThatThrownBy(() -> check(environment, "dev"))
				.hasMessageContaining("DB_PASSWORD_HARVEST_DEV")
				.message().doesNotContain(NOT_THE_LOGIN);
	}

	@ParameterizedTest
	@EnumSource(EnvironmentProfile.class)
	void everyProfilePassesWithItsOwnYaml(EnvironmentProfile profile) {
		StandardEnvironment environment = withLoginVariablesSet(new StandardEnvironment());
		ConfigDataEnvironmentPostProcessor.applyTo(environment, new DefaultResourceLoader(),
				new DefaultBootstrapContext(), profile.profileName());

		assertThat(EnvironmentProfile.checkActive(environment, new DefaultResourceLoader())).isEqualTo(profile);
	}

	// Tests run on their test JVM's own throwaway server, which needs no login variables (ADR 0014).
	@Test
	void theTestProfileNeedsNoLoginVariables() {
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
		ConfigDataEnvironmentPostProcessor.applyTo(environment, new DefaultResourceLoader(),
				new DefaultBootstrapContext(), "test");

		assertThat(EnvironmentProfile.checkActive(environment, new DefaultResourceLoader()))
				.isEqualTo(EnvironmentProfile.TEST);
	}

	@Test
	void theTestProfilesYamlNamesTheDisposableDatabase() {
		StandardEnvironment environment = new StandardEnvironment();
		ConfigDataEnvironmentPostProcessor.applyTo(environment, new DefaultResourceLoader(),
				new DefaultBootstrapContext(), "test");
		String database = Binder.get(environment).bind("harvester.db.name", String.class).orElse("");

		assertThat(EnvironmentProfile.TEST.isDisposable(database)).isTrue();
	}

	@ParameterizedTest
	@EnumSource(value = EnvironmentProfile.class, names = "TEST", mode = EnumSource.Mode.EXCLUDE)
	void onlyTheTestProfileHasADisposableDatabase(EnvironmentProfile profile) {
		assertThat(profile.isDisposable("harvester_test")).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = { "harvester_dev", "harvester_prod", "harvester_test_copy", "" })
	void theTestProfileMayWipeOnlyItsOwnDatabase(String database) {
		assertThat(EnvironmentProfile.TEST.isDisposable(database)).isFalse();
	}

	@Test
	void theTestProfileMayWipeATestRunsOwnSchema() {
		assertThat(EnvironmentProfile.TEST.isDisposableSchema("test_0123456789ab")).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "public", "test_", "TEST_0123456789ab", "test_0123;drop", "harvester", "" })
	void theTestProfileMayWipeNoOtherSchema(String schema) {
		assertThat(EnvironmentProfile.TEST.isDisposableSchema(schema)).isFalse();
	}

	@ParameterizedTest
	@EnumSource(value = EnvironmentProfile.class, names = "TEST", mode = EnumSource.Mode.EXCLUDE)
	void onlyTheTestProfileHasDisposableSchemas(EnvironmentProfile profile) {
		assertThat(profile.isDisposableSchema("test_0123456789ab")).isFalse();
	}

	@Test
	void theOnlyActiveProfileIsFoundOnlyWhenExactlyOneKnownProfileIsActive() {
		assertThat(EnvironmentProfile.theOnlyActive(active("test"))).contains(EnvironmentProfile.TEST);
		assertThat(EnvironmentProfile.theOnlyActive(active())).isEmpty();
		assertThat(EnvironmentProfile.theOnlyActive(active("test", "dev"))).isEmpty();
		assertThat(EnvironmentProfile.theOnlyActive(active("staging"))).isEmpty();
	}

	private static MockEnvironment active(String... profiles) {
		MockEnvironment environment = new MockEnvironment();
		environment.setActiveProfiles(profiles);
		return environment;
	}

	/** A well-formed dev-profile setup, with login variables set to stand-in values. */
	private static MockEnvironment wellFormedSetup() {
		return new MockEnvironment()
				.withProperty("harvester.db.host", "localhost")
				.withProperty("harvester.db.port", "5432")
				.withProperty("harvester.db.name", "harvester_dev")
				.withProperty("harvester.db.username", "${DB_USER_HARVEST_DEV}")
				.withProperty("harvester.db.password", "${DB_PASSWORD_HARVEST_DEV}")
				.withProperty("DB_USER_HARVEST_DEV", "stand-in-user")
				.withProperty("DB_PASSWORD_HARVEST_DEV", "stand-in-password");
	}

	private static MockEnvironment withoutProperty(MockEnvironment environment, String key) {
		MapPropertySource properties = (MapPropertySource) environment.getPropertySources()
				.get(MockPropertySource.MOCK_PROPERTIES_PROPERTY_SOURCE_NAME);
		properties.getSource().remove(key);
		return environment;
	}

	/** Stand-in values, so the check passes whichever login variables this machine has. */
	private static StandardEnvironment withLoginVariablesSet(StandardEnvironment environment) {
		environment.getPropertySources().addFirst(new MapPropertySource("stand-in logins", Map.of(
				"DB_USER_HARVEST_DEV", "stand-in", "DB_PASSWORD_HARVEST_DEV", "stand-in",
				"DB_USER_HARVEST_PROD", "stand-in", "DB_PASSWORD_HARVEST_PROD", "stand-in")));
		return environment;
	}

	private static EnvironmentProfile check(MockEnvironment environment, String... profiles) {
		environment.setActiveProfiles(profiles);
		ResourceLoader resourceLoader = new DefaultResourceLoader();
		return EnvironmentProfile.checkActive(environment, resourceLoader);
	}
}
