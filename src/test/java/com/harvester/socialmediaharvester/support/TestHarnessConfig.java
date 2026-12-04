package com.harvester.socialmediaharvester.support;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.flywaydb.core.Flyway;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.security.TokenEncryptor;
import com.harvester.socialmediaharvester.service.CollectionScheduler;
import com.harvester.socialmediaharvester.service.UserAccountService;

@TestConfiguration(proxyBeanMethods = false)
public class TestHarnessConfig {

	/** Static so it outlives each test context: the schema is opened once per test run, not once per context. */
	private static final AtomicBoolean RUN_SCHEMA_OPENED_AND_CLEANED = new AtomicBoolean();

	private static final String BCRYPT = "bcrypt";
	static final int LOWEST_BCRYPT_STRENGTH = 4;

	/**
	 * Creates this run's own schema and builds it from the migrations when the first test context starts. Clean
	 * empties only that schema, Flyway's only one. Later contexts only migrate, so they never wipe data under a
	 * context that is still cached. Schema ages are wall-clock time shared with other runs, not the TestClock.
	 */
	@Bean
	FlywayMigrationStrategy openRunSchemaOnceThenMigrate() {
		return flyway -> {
			if (RUN_SCHEMA_OPENED_AND_CLEANED.compareAndSet(false, true)) {
				TestSchema.openThisRun(flyway.getConfiguration().getDataSource(), Clock.systemUTC());
				flyway.clean();
			}
			flyway.migrate();
		};
	}

	/**
	 * Hashes as production does, {bcrypt} prefix included, but at bcrypt's lowest strength: production's 10 took half
	 * the test run's CPU. Hashes with another prefix are checked by production's encoder.
	 */
	@Bean
	@Primary
	PasswordEncoder lowStrengthPasswordEncoder() {
		DelegatingPasswordEncoder encoder = new DelegatingPasswordEncoder(BCRYPT,
				Map.of(BCRYPT, new BCryptPasswordEncoder(LOWEST_BCRYPT_STRENGTH)));
		encoder.setDefaultPasswordEncoderForMatches(PasswordEncoderFactories.createDelegatingPasswordEncoder());
		return encoder;
	}

	@Bean
	DatabaseReset databaseReset(DatabaseClient database, Flyway flyway) {
		return new DatabaseReset(database, flyway.getConfiguration().getTable());
	}

	@Bean
	@Primary
	TestClock testClock() {
		return new TestClock();
	}

	/** Being a mail sender bean, it also keeps Spring Boot from building one for an SMTP server. */
	@Bean
	RecordingMailSender recordingMailSender() {
		return new RecordingMailSender();
	}

	@Bean
	UserAccountRows userAccountRows(DatabaseClient database) {
		return new UserAccountRows(database);
	}

	@Bean
	HandleRows handleRows(DatabaseClient database) {
		return new HandleRows(database);
	}

	@Bean
	PostRows postRows(DatabaseClient database) {
		return new PostRows(database);
	}

	@Bean
	AuthorizationRows authorizationRows(DatabaseClient database, TokenEncryptor encryptor) {
		return new AuthorizationRows(database, encryptor);
	}

	@Bean
	CollectedRows collectedRows(DatabaseClient database) {
		return new CollectedRows(database);
	}

	@Bean
	SchedulerTicks schedulerTicks(CollectionScheduler scheduler) {
		return new SchedulerTicks(scheduler);
	}

	@Bean
	ManualRuns manualRuns(SchedulerTicks scheduler) {
		return new ManualRuns(scheduler);
	}

	@Bean
	SignIn signIn(WebTestClient client, FirstAdminProperties firstAdmin, UserAccountService accounts) {
		return new SignIn(client, firstAdmin, accounts);
	}
}
