package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.r2dbc.autoconfigure.R2dbcProperties;
import org.springframework.r2dbc.core.DatabaseClient;

import com.harvester.socialmediaharvester.config.DatabaseProperties;
import com.harvester.socialmediaharvester.config.TestRunSchemaName;
import com.harvester.socialmediaharvester.model.Role;

import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactoryOptions;
import io.r2dbc.spi.Option;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

/**
 * Each test run works in its own schema of harvester_test, so runs started side by side never touch each other's
 * tables, and schemas left behind by killed runs are cleaned up without touching one still in use.
 */
@AppTest
class TestSchemaTest {

	private static final String OTHER_RUN_EMAIL = "other.run@harvester.test";

	@Autowired
	DatabaseClient database;

	@Autowired
	Flyway flyway;

	@Autowired
	R2dbcProperties r2dbc;

	@Autowired
	DatabaseProperties databaseProperties;

	@Autowired
	SignIn signIn;

	private final List<TestSchema> opened = new ArrayList<>();

	@AfterEach
	void closeSchemasThisTestOpened() {
		opened.forEach(TestSchema::close);
	}

	@Test
	void thisRunMigratesIntoAndQueriesItsOwnSchema() {
		String thisRun = TestSchema.thisRunName().value();
		assertThat(TestRunSchemaName.parse(thisRun)).isPresent();
		assertThat(flyway.getConfiguration().getSchemas()).containsExactly(thisRun);

		StepVerifier.create(database.sql("SELECT current_schema() AS schema")
				.map(row -> row.get("schema", String.class)).one())
				.expectNext(thisRun)
				.verifyComplete();
	}

	@Test
	void twoRunsAtTheSameTimeSeeOnlyTheirOwnRows() {
		TestSchema otherRun = open(RandomTestRunSchemaName.next(), Instant.now());
		flywayFor(otherRun).migrate();
		DatabaseClient otherRunDatabase = databaseClientFor(otherRun);

		StepVerifier.create(new UserAccountRows(otherRunDatabase)
				.insert(OTHER_RUN_EMAIL, "other.run", "not-a-hash", Role.VIEWER, TestClock.START))
				.verifyComplete();

		StepVerifier.create(emails(database)).expectNext(signIn.firstAdminEmail()).verifyComplete();
		StepVerifier.create(emails(otherRunDatabase)).expectNext(OTHER_RUN_EMAIL).verifyComplete();
	}

	@Test
	void anotherRunsCleanLeavesThisRunsTablesAlone() {
		Flyway otherRun = flywayFor(open(RandomTestRunSchemaName.next(), Instant.now()));
		otherRun.migrate();

		otherRun.clean();

		StepVerifier.create(emails(database)).expectNext(signIn.firstAdminEmail()).verifyComplete();
	}

	@Test
	void thisRunsSchemaIsDroppedWhenTheJvmExits() {
		Thread dropThisRun = TestSchema.dropThisRunOnExit().orElseThrow();

		// The JVM tells whether a hook is registered only by removing it, so it is put straight back.
		boolean registered = Runtime.getRuntime().removeShutdownHook(dropThisRun);
		if (registered) {
			Runtime.getRuntime().addShutdownHook(dropThisRun);
		}

		assertThat(registered).isTrue();
	}

	@Test
	void aRunDropsItsSchemaWhenItEnds() throws SQLException {
		TestSchema run = TestSchema.open(dataSource(), RandomTestRunSchemaName.next(), Instant.now());
		assertThat(schemaExists(run.name())).isTrue();

		run.close();

		assertThat(schemaExists(run.name())).isFalse();
	}

	@Test
	void aSchemaLeftByAKilledRunIsDroppedOnceItIsStale() throws SQLException {
		Instant now = Instant.now();
		TestSchema killedLongAgo = open(RandomTestRunSchemaName.next(),
				now.minus(TestSchema.STALE_AFTER).minusSeconds(60));
		killedLongAgo.abandon();

		TestSchema.dropStale(dataSource(), now);

		// Gone, not "this call dropped it": another run's sweep may drop it first.
		assertThat(schemaExists(killedLongAgo.name())).isFalse();
	}

	@Test
	void aRecentlyKilledRunsSchemaIsKept() throws SQLException {
		Instant now = Instant.now();
		TestSchema killedRecently = open(RandomTestRunSchemaName.next(), now.minus(Duration.ofMinutes(5)));
		killedRecently.abandon();

		assertThat(TestSchema.dropStale(dataSource(), now)).doesNotContain(killedRecently.name());
		assertThat(schemaExists(killedRecently.name())).isTrue();
	}

	@Test
	void anOldSchemaStillInUseIsKept() throws SQLException {
		Instant now = Instant.now();
		TestSchema longRunning = open(RandomTestRunSchemaName.next(),
				now.minus(TestSchema.STALE_AFTER).minusSeconds(60));

		assertThat(TestSchema.dropStale(dataSource(), now)).doesNotContain(longRunning.name());
		assertThat(schemaExists(longRunning.name())).isTrue();
	}

	private TestSchema open(TestRunSchemaName name, Instant createdAt) {
		TestSchema schema = TestSchema.open(dataSource(), name, createdAt);
		opened.add(schema);
		return schema;
	}

	private DataSource dataSource() {
		return flyway.getConfiguration().getDataSource();
	}

	/** A second run's Flyway: the same database and login, its own schema. */
	private Flyway flywayFor(TestSchema run) {
		return Flyway.configure().dataSource(dataSource()).schemas(run.name().value()).cleanDisabled(false).load();
	}

	/** A second run's connections: the same database and login, its own schema. */
	private DatabaseClient databaseClientFor(TestSchema run) {
		ConnectionFactoryOptions options = ConnectionFactoryOptions.parse(r2dbc.getUrl()).mutate()
				.option(ConnectionFactoryOptions.USER, r2dbc.getUsername())
				.option(ConnectionFactoryOptions.PASSWORD, databaseProperties.password().reveal())
				.option(Option.valueOf("schema"), run.name().value())
				.build();
		return DatabaseClient.create(ConnectionFactories.get(options));
	}

	private static Flux<String> emails(DatabaseClient client) {
		return client.sql("SELECT email FROM user_account").map(row -> row.get("email", String.class)).all();
	}

	private boolean schemaExists(TestRunSchemaName name) throws SQLException {
		try (Connection connection = dataSource().getConnection();
				PreparedStatement statement = connection.prepareStatement(
						"SELECT count(*) FROM pg_namespace WHERE nspname = ?")) {
			statement.setString(1, name.value());
			try (ResultSet result = statement.executeQuery()) {
				result.next();
				return result.getInt(1) == 1;
			}
		}
	}
}
