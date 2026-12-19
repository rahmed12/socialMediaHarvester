package com.harvester.socialmediaharvester.support;

import static com.harvester.socialmediaharvester.support.YamlPropertySourceFactory.TEST_CONFIG;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;

import com.harvester.socialmediaharvester.config.DatabaseProperties;
import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.support.ThrowawayPostgres.Login;

/**
 * An application-test.yml as the {@link AppFromJar} given these arguments and environment variables reads it: the
 * arguments first, then those variables, then the file. This JVM's own environment fills in only what is left.
 */
final class JarSettings {

	private final StandardEnvironment settings = new StandardEnvironment();

	JarSettings(Path config, Map<String, String> arguments, Map<String, String> environment) {
		MutablePropertySources sources = settings.getPropertySources();
		try {
			sources.addFirst(new YamlPropertySourceFactory().createPropertySource(config.getFileName().toString(),
					new EncodedResource(new FileSystemResource(config))));
		}
		catch (IOException failure) {
			throw new UncheckedIOException("Could not read " + config, failure);
		}
		// Named like the real one, so binding maps HARVESTER_FIRST_ADMIN_PASSWORD to harvester.first-admin.password.
		sources.addFirst(new SystemEnvironmentPropertySource(
				"app-" + StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, new HashMap<>(environment)));
		sources.addFirst(new MapPropertySource("app-arguments", new HashMap<>(arguments)));
	}

	/** The first Admin the app creates at startup. */
	FirstAdminProperties firstAdmin() {
		return Binder.get(settings).bindOrCreate(FirstAdminProperties.PREFIX, FirstAdminProperties.class);
	}

	/** The app's database login on its server; its values are never printed. */
	PGSimpleDataSource dataSource() {
		DatabaseProperties database;
		String user;
		try {
			database = Binder.get(settings).bindOrCreate(DatabaseProperties.PREFIX, DatabaseProperties.class);
			user = settings.getRequiredProperty(DatabaseProperties.PREFIX + ".username");
		}
		catch (RuntimeException unresolved) {
			throw new IllegalStateException("Set " + Login.USER_VARIABLE + " and " + Login.PASSWORD_VARIABLE + ": "
					+ TEST_CONFIG + " reads the test database login from them.");
		}
		PGSimpleDataSource dataSource = new PGSimpleDataSource();
		dataSource.setServerNames(new String[] { database.host() });
		dataSource.setPortNumbers(new int[] { database.port() });
		dataSource.setDatabaseName(database.name());
		dataSource.setUser(user);
		dataSource.setPassword(database.password().reveal());
		return dataSource;
	}
}
