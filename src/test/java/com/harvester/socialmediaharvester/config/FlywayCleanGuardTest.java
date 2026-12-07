package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.stream.Stream;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.DefaultResourceLoader;

import com.harvester.socialmediaharvester.support.RandomTestRunSchemaName;

/**
 * Spring Boot applies the guard to the real Flyway bean: in the dev profile clean is refused even when
 * configured on. The connection is the test profile's and the schema a fresh random one no run uses, so a broken
 * guard can wipe nothing another test, or another run, relies on.
 */
class FlywayCleanGuardTest {

	private static final String UNUSED_TEST_SCHEMA = RandomTestRunSchemaName.next().value();
	/** Startup would otherwise migrate, creating the unused schema and leaving it behind. */
	private static final FlywayMigrationStrategy MIGRATE_NOTHING = flyway -> {
	};

	private static final String[] FLYWAY_CONNECTION = { "spring.flyway.url", "spring.flyway.user" };

	@Test
	void cleanIsRefusedInTheDevProfileEvenWhenConfiguredOn() {
		new ApplicationContextRunner()
				.withConfiguration(AutoConfigurations.of(FlywayAutoConfiguration.class))
				.withBean(FlywayCleanGuard.class)
				.withBean(FlywayMigrationStrategy.class, () -> MIGRATE_NOTHING)
				.withInitializer(context -> context.getEnvironment().setActiveProfiles("dev"))
				.withPropertyValues(testDatabaseConnection())
				.withPropertyValues("spring.flyway.clean-disabled=false", "spring.flyway.schemas=" + UNUSED_TEST_SCHEMA)
				.run(context -> assertThatThrownBy(context.getBean(Flyway.class)::clean)
						.isInstanceOf(FlywayException.class)
						.hasMessageContaining("clean"));
	}

	private static String[] testDatabaseConnection() {
		StandardEnvironment testProfile = new StandardEnvironment();
		ConfigDataEnvironmentPostProcessor.applyTo(testProfile, new DefaultResourceLoader(),
				new DefaultBootstrapContext(), "test");
		// Only Flyway's auto-configuration runs here, not DatabaseLoginConfig, so the password goes in directly.
		String password = "spring.flyway.password="
				+ testProfile.getRequiredProperty(DatabaseProperties.PREFIX + ".password");
		return Stream.concat(
				Arrays.stream(FLYWAY_CONNECTION).map(key -> key + "=" + testProfile.getRequiredProperty(key)),
				Stream.of(password)).toArray(String[]::new);
	}
}
