package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import com.harvester.socialmediaharvester.config.DatabaseProperties;
import com.harvester.socialmediaharvester.config.FirstAdminProperties;

/** A shell that runs the build can't change a setting application-test.yml gives; the shell is faked here. */
class TestSettingsInitializerTest {

	private static final String USERNAME = FirstAdminProperties.PREFIX + ".username";

	@Test
	void aShellVariableForASettingTheTestProfileGivesLoses() {
		StandardEnvironment environment = withShell(Map.of("HARVESTER_FIRST_ADMIN_USERNAME", "admin"));

		initialize(environment);

		assertThat(environment.getProperty(USERNAME)).isEqualTo("first.admin");
	}

	@Test
	void theTestProfilesPlaceholdersStillReadTheShell() {
		StandardEnvironment environment = withShell(Map.of("DB_USER_HARVEST_TEST", "login-from-the-shell"));

		initialize(environment);

		assertThat(environment.getProperty(DatabaseProperties.PREFIX + ".username")).isEqualTo("login-from-the-shell");
	}

	@Test
	void systemPropertiesStillWinOverTheTestProfile() {
		StandardEnvironment environment = withShell(Map.of());
		environment.getPropertySources().replace(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME,
				new MapPropertySource(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME,
						Map.of(USERNAME, "from.a.system.property")));

		initialize(environment);

		assertThat(environment.getProperty(USERNAME)).isEqualTo("from.a.system.property");
	}

	@Test
	void testPropertiesStillWinOverTheTestProfile() {
		StandardEnvironment environment = withShell(Map.of());
		environment.getPropertySources().addFirst(
				new MapPropertySource("Inlined Test Properties", Map.of(USERNAME, "from.a.test.property")));

		initialize(environment);

		assertThat(environment.getProperty(USERNAME)).isEqualTo("from.a.test.property");
	}

	/** An environment whose only system properties and environment variables are the given ones. */
	private static StandardEnvironment withShell(Map<String, Object> variables) {
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources().replace(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME,
				new MapPropertySource(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME, Map.of()));
		environment.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
				new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
						variables));
		return environment;
	}

	private static void initialize(StandardEnvironment environment) {
		try (GenericApplicationContext context = new GenericApplicationContext()) {
			context.setEnvironment(environment);
			new TestSettingsInitializer().initialize(context);
		}
	}
}
