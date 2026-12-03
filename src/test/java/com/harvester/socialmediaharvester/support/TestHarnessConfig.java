package com.harvester.socialmediaharvester.support;

import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;

@TestConfiguration(proxyBeanMethods = false)
public class TestHarnessConfig {

	/** Static so it outlives each test context: the schema is wiped once per test run, not once per context. */
	private static final AtomicBoolean CLEANED = new AtomicBoolean();

	/**
	 * Creates this run's own schema and builds it from the migrations when the first test context starts. Clean
	 * empties only that schema, Flyway's only one. Later contexts only migrate, so they never wipe data under a
	 * context that is still cached.
	 */
	@Bean
	FlywayMigrationStrategy cleanOnceThenMigrate() {
		return flyway -> {
			if (CLEANED.compareAndSet(false, true)) {
				TestSchema.openThisRun(flyway.getConfiguration().getDataSource());
				flyway.clean();
			}
			flyway.migrate();
		};
	}

	@Bean
	@Primary
	TestClock testClock() {
		return new TestClock();
	}

	@Bean(destroyMethod = "close")
	PlatformApiStub platformApiStub() {
		return new PlatformApiStub();
	}

	@Bean
	UserAccountRows userAccountRows(DatabaseClient database) {
		return new UserAccountRows(database);
	}

	@Bean
	SignIn signIn(WebTestClient client, FirstAdminProperties firstAdmin) {
		return new SignIn(client, firstAdmin);
	}
}
