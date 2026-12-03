package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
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

import com.harvester.socialmediaharvester.model.Role;

import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactoryOptions;
import io.r2dbc.spi.Option;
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
	SignIn signIn;

	private final List<TestSchema> opened = new ArrayList<>();

	@AfterEach
	void closeSchemasThisTestOpened() {
		opened.forEach(TestSchema::close);
	}

	@Test
	void thisRunMigratesIntoAndQueriesItsOwnSchema() {
		assertThat(TestSchema.thisRunName()).matches("test_[a-z0-9]+").isNotEqualTo(TestSchema.randomName());
		assertThat(flyway.getConfiguration().getSchemas()).containsExactly(TestSchema.thisRunName());

		StepVerifier.create(database.sql("SELECT current_schema() AS schema")
				.map(row -> row.get("schema", String.class)).one())
				.expectNext(TestSchema.thisRunName())
				.verifyComplete();
	}

	@Test
	void twoRunsAtTheSameTimeSeeOnlyTheirOwnRows() {
		TestSchema otherRun = open(TestSchema.randomName(), Instant.now());
		Flyway.configure().dataSource(dataSource()).schemas(otherRun.name()).load().migrate();
		DatabaseClient otherRunDatabase = databaseClientFor(otherRun);

		StepVerifier.create(new UserAccountRows(otherRunDatabase)
				.insert(OTHER_RUN_EMAIL, "not-a-hash", Role.VIEWER, TestClock.START))
				.verifyComplete();

		StepVerifier.create(emails(database)).expectNext(signIn.firstAdminEmail()).verifyComplete();
		StepVerifier.create(emails(otherRunDatabase)).expectNext(OTHER_RUN_EMAIL).verifyComplete();
	}

	@Test
	void aRunDropsItsSchemaWhenItEnds() throws SQLException {
		TestSchema run = TestSchema.open(dataSource(), TestSchema.randomName(), Instant.now());
		assertThat(schemaExists(run.name())).isTrue();

		run.close();

		assertThat(schemaExists(run.name())).isFalse();
	}

	@Test
	void aSchemaLeftByAKilledRunIsDroppedOnceItIsStale() throws SQLException {
		Instant now = Instant.now();
		TestSchema killedLongAgo = open(TestSchema.randomName(), now.minus(TestSchema.STALE_AFTER).minusSeconds(60));
		killedLongAgo.abandon();

		assertThat(TestSchema.dropStale(dataSource(), now)).contains(killedLongAgo.name());
		assertThat(schemaExists(killedLongAgo.name())).isFalse();
	}

	@Test
	void aRecentlyKilledRunsSchemaIsKept() throws SQLException {
		Instant now = Instant.now();
		TestSchema killedRecently = open(TestSchema.randomName(), now.minus(Duration.ofMinutes(5)));
		killedRecently.abandon();

		assertThat(TestSchema.dropStale(dataSource(), now)).doesNotContain(killedRecently.name());
		assertThat(schemaExists(killedRecently.name())).isTrue();
	}

	@Test
	void anOldSchemaStillInUseIsKept() throws SQLException {
		Instant now = Instant.now();
		TestSchema longRunning = open(TestSchema.randomName(), now.minus(TestSchema.STALE_AFTER).minusSeconds(60));

		assertThat(TestSchema.dropStale(dataSource(), now))
				.doesNotContain(longRunning.name(), TestSchema.thisRunName(), "public");
		assertThat(schemaExists(longRunning.name())).isTrue();
		assertThat(schemaExists(TestSchema.thisRunName())).isTrue();
	}

	private TestSchema open(String name, Instant createdAt) {
		TestSchema schema = TestSchema.open(dataSource(), name, createdAt);
		opened.add(schema);
		return schema;
	}

	private DataSource dataSource() {
		return flyway.getConfiguration().getDataSource();
	}

	/** A second run's connections: the same database and login, its own schema. */
	private DatabaseClient databaseClientFor(TestSchema run) {
		ConnectionFactoryOptions options = ConnectionFactoryOptions.parse(r2dbc.getUrl()).mutate()
				.option(ConnectionFactoryOptions.USER, r2dbc.getUsername())
				.option(ConnectionFactoryOptions.PASSWORD, r2dbc.getPassword())
				.option(Option.valueOf("schema"), run.name())
				.build();
		return DatabaseClient.create(ConnectionFactories.get(options));
	}

	private static reactor.core.publisher.Flux<String> emails(DatabaseClient client) {
		return client.sql("SELECT email FROM user_account").map(row -> row.get("email", String.class)).all();
	}

	private boolean schemaExists(String name) throws SQLException {
		try (Connection connection = dataSource().getConnection();
				Statement statement = connection.createStatement();
				ResultSet result = statement.executeQuery(
						"SELECT count(*) FROM pg_namespace WHERE nspname = '" + name + "'")) {
			result.next();
			return result.getInt(1) == 1;
		}
	}
}
