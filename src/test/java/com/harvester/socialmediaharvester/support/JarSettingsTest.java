package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;

/** The settings an app from its jar reads, in its order: its arguments, then its environment, then the file. */
class JarSettingsTest {

	private static final String CONFIG = """
			harvester:
			  db:
			    host: 127.0.0.1
			    port: 5432
			    name: harvester_test
			    username: ${LOGIN_VARIABLE_FOR_JAR_SETTINGS_TEST}
			    password: ${PASSWORD_VARIABLE_FOR_JAR_SETTINGS_TEST}
			  first-admin:
			    email: first.admin@harvester.test
			    username: first.admin
			    password: the-file-password
			""";

	@TempDir
	Path folder;

	private Path config;

	@BeforeEach
	void writeTheConfigFile() throws IOException {
		config = Files.writeString(folder.resolve("application-test.yml"), CONFIG);
	}

	@Test
	void theFirstAdminIsTheFilesWhenTheAppGetsNoOtherValues() {
		FirstAdminProperties firstAdmin = new JarSettings(config, Map.of(), Map.of()).firstAdmin();

		assertThat(firstAdmin.email()).isEqualTo("first.admin@harvester.test");
		assertThat(firstAdmin.username()).isEqualTo("first.admin");
		assertThat(firstAdmin.password().reveal()).isEqualTo("the-file-password");
	}

	@Test
	void anEnvironmentVariableTheAppGetsWinsOverTheFile() {
		JarSettings settings = new JarSettings(config, Map.of(),
				Map.of("HARVESTER_FIRST_ADMIN_PASSWORD", "from-the-app-environment"));

		assertThat(settings.firstAdmin().password().reveal()).isEqualTo("from-the-app-environment");
	}

	@Test
	void anArgumentTheAppGetsWinsOverItsEnvironment() {
		JarSettings settings = new JarSettings(config,
				Map.of(FirstAdminProperties.PREFIX + ".password", "from-an-argument"),
				Map.of("HARVESTER_FIRST_ADMIN_PASSWORD", "from-the-app-environment"));

		assertThat(settings.firstAdmin().password().reveal()).isEqualTo("from-an-argument");
	}

	@Test
	void theDatabaseLoginIsFilledInFromTheAppEnvironment() {
		JarSettings settings = new JarSettings(config, Map.of(), Map.of("LOGIN_VARIABLE_FOR_JAR_SETTINGS_TEST",
				"local_login", "PASSWORD_VARIABLE_FOR_JAR_SETTINGS_TEST", "local-password"));

		PGSimpleDataSource dataSource = settings.dataSource();

		assertThat(dataSource.getUser()).isEqualTo("local_login");
		assertThat(dataSource.getPassword()).isEqualTo("local-password");
		assertThat(dataSource.getDatabaseName()).isEqualTo("harvester_test");
	}

	@Test
	void withoutTheDatabaseLoginItSaysWhichVariablesToSet() {
		JarSettings settings = new JarSettings(config, Map.of(), Map.of());

		assertThatThrownBy(settings::dataSource).isInstanceOf(IllegalStateException.class)
				.hasMessage("Set DB_USER_HARVEST_TEST and DB_PASSWORD_HARVEST_TEST: application-test.yml reads the"
						+ " test database login from them.");
	}
}
