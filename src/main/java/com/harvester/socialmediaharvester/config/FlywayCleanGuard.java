package com.harvester.socialmediaharvester.config;

import java.util.Arrays;
import java.util.stream.Stream;

import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Flyway {@code clean} wipes a database, and only a test run's own schema in the disposable test database may be
 * wiped. A profile alone can be mis-wired to a real database or to {@code public}, so the target is checked too.
 */
@Component
class FlywayCleanGuard implements FlywayConfigurationCustomizer {

	private static final String FLYWAY_URL_PROPERTY = "spring.flyway.url";

	private final Environment environment;

	FlywayCleanGuard(Environment environment) {
		this.environment = environment;
	}

	@Override
	public void customize(FluentConfiguration configuration) {
		if (!targetsDisposableSchemas(configuration)) {
			configuration.cleanDisabled(true);
		}
	}

	/** A profile alone can be mis-wired, so Flyway's database and schemas are checked too: ADR 0013. */
	private boolean targetsDisposableSchemas(Configuration configuration) {
		String flywayTarget = databaseName(environment.getProperty(FLYWAY_URL_PROPERTY, ""));
		return EnvironmentProfile.theOnlyActive(environment)
				.filter(profile -> profile.isDisposable(flywayTarget))
				.filter(profile -> emptiesOnlyThisRunsSchema(profile, configuration))
				.isPresent();
	}

	/** With no schemas named, clean would empty the connection's own schema, usually {@code public}. */
	private boolean emptiesOnlyThisRunsSchema(EnvironmentProfile profile, Configuration configuration) {
		String thisRunsSchema = environment.getProperty(TestRunSchemaName.PROPERTY);
		return profile.isDisposableSchema(thisRunsSchema)
				&& configuration.getSchemas().length > 0
				&& schemasCleanWouldEmpty(configuration).allMatch(schema -> schema.equals(thisRunsSchema));
	}

	private static Stream<String> schemasCleanWouldEmpty(Configuration configuration) {
		Stream<String> defaultSchema = Stream.ofNullable(configuration.getDefaultSchema());
		return Stream.concat(defaultSchema, Arrays.stream(configuration.getSchemas()));
	}

	private static String databaseName(String jdbcUrl) {
		String withoutParameters = jdbcUrl.split("\\?", 2)[0];
		return withoutParameters.substring(withoutParameters.lastIndexOf('/') + 1);
	}
}
