package com.harvester.socialmediaharvester.config;

import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Flyway {@code clean} wipes a database, and only the disposable test database may be wiped.
 * A profile alone can be mis-wired to a real database, so the target is checked too.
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
		if (!targetsDisposableDatabase()) {
			configuration.cleanDisabled(true);
		}
	}

	/** Exactly one profile is active and it says Flyway's target database may be wiped. */
	private boolean targetsDisposableDatabase() {
		String flywayTarget = databaseName(environment.getProperty(FLYWAY_URL_PROPERTY, ""));
		return EnvironmentProfile.theOnlyActive(environment)
				.map(profile -> profile.isDisposable(flywayTarget))
				.orElse(false);
	}

	private static String databaseName(String jdbcUrl) {
		String withoutParameters = jdbcUrl.split("\\?", 2)[0];
		return withoutParameters.substring(withoutParameters.lastIndexOf('/') + 1);
	}
}
