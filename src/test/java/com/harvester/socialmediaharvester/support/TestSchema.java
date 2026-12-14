package com.harvester.socialmediaharvester.support;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.harvester.socialmediaharvester.config.TestRunSchemaName;

/**
 * One test run's own schema in harvester_test, so runs side by side never share tables; held by a lease connection
 * named after it, and dropped by a later run once stale and unheld: ADR 0013. JDBC, on the JUnit thread.
 */
public final class TestSchema implements AutoCloseable {

	/** Long enough that no live run, even a slow {@code verify}, is ever older. */
	static final Duration STALE_AFTER = Duration.ofHours(3);

	private static final Logger log = LoggerFactory.getLogger(TestSchema.class);
	private static final TestRunSchemaName THIS_RUN_NAME = RandomTestRunSchemaName.next();
	private static final String NAME_THE_CONNECTION = "SELECT set_config('application_name', ?, false)";
	private static final String UNHELD_SCHEMAS_OF_THIS_LOGIN = """
			SELECT n.nspname, obj_description(n.oid, 'pg_namespace') AS created_at
			FROM pg_namespace n
			WHERE pg_get_userbyid(n.nspowner) = current_user
			  AND NOT EXISTS (SELECT 1 FROM pg_stat_activity a
			                  WHERE a.datname = current_database() AND a.application_name = n.nspname)
			""";

	private static TestSchema thisRun;
	private static Thread dropThisRunOnExit;

	private final DataSource dataSource;
	private final TestRunSchemaName name;
	private final Connection lease;

	private TestSchema(DataSource dataSource, TestRunSchemaName name, Connection lease) {
		this.dataSource = dataSource;
		this.name = name;
		this.lease = lease;
	}

	/** This run's schema name, the same for every test context in the JVM. */
	public static TestRunSchemaName thisRunName() {
		return THIS_RUN_NAME;
	}

	/**
	 * Drops stale schemas, then creates this run's own and drops it again when the JVM exits. Later calls do
	 * nothing, so only the first test context to start does this.
	 */
	static synchronized void openThisRun(DataSource dataSource, Clock clock) {
		if (thisRun != null) {
			return;
		}
		dropStale(dataSource, clock.instant());
		thisRun = open(dataSource, THIS_RUN_NAME, clock.instant());
		dropThisRunOnExit = new Thread(thisRun::close, "drop-" + THIS_RUN_NAME);
		Runtime.getRuntime().addShutdownHook(dropThisRunOnExit);
	}

	/** The shutdown hook that drops this run's schema, once {@link #openThisRun} has registered it. */
	static synchronized Optional<Thread> dropThisRunOnExit() {
		return Optional.ofNullable(dropThisRunOnExit);
	}

	/** Takes the lease on a new schema, created at {@code createdAt}, and creates it. */
	public static TestSchema open(DataSource dataSource, TestRunSchemaName name, Instant createdAt) {
		try {
			Connection lease = dataSource.getConnection();
			try (PreparedStatement nameTheLease = lease.prepareStatement(NAME_THE_CONNECTION);
					Statement statement = lease.createStatement()) {
				nameTheLease.setString(1, name.value());
				nameTheLease.execute();
				lease.setAutoCommit(false);
				statement.execute("CREATE SCHEMA " + identifier(name));
				statement.execute("COMMENT ON SCHEMA " + identifier(name) + " IS " + literal(createdAt.toString()));
				lease.commit();
				lease.setAutoCommit(true);
			}
			return new TestSchema(dataSource, name, lease);
		}
		catch (SQLException failure) {
			throw new IllegalStateException("Could not create test schema " + name, failure);
		}
	}

	public TestRunSchemaName name() {
		return name;
	}

	/** Lets go of the schema without dropping it, as a killed run would. */
	void abandon() {
		try {
			lease.close();
		}
		catch (SQLException failure) {
			throw new IllegalStateException("Could not release test schema " + name, failure);
		}
	}

	/** Drops the schema and everything in it, then lets go of the lease, if it still holds it. */
	@Override
	public void close() {
		try (Connection connection = lease.isClosed() ? dataSource.getConnection() : lease) {
			drop(connection, name);
		}
		catch (SQLException failure) {
			log.warn("Could not drop test schema {}; a later run drops it once it is stale", name, failure);
		}
	}

	/**
	 * Drops every test run schema the database user owns that is older than {@link #STALE_AFTER} and held by no
	 * open connection. A schema whose age cannot be read is kept. Returns the names dropped.
	 */
	static List<TestRunSchemaName> dropStale(DataSource dataSource, Instant now) {
		List<TestRunSchemaName> dropped = new ArrayList<>();
		try (Connection connection = dataSource.getConnection()) {
			for (TestRunSchemaName name : unheldSchemasOlderThan(connection, now.minus(STALE_AFTER))) {
				try {
					drop(connection, name);
					dropped.add(name);
					log.info("Dropped stale test schema {}", name);
				}
				catch (SQLException failure) {
					log.warn("Could not drop stale test schema {}", name, failure);
				}
			}
		}
		catch (SQLException failure) {
			log.warn("Could not look for stale test schemas", failure);
		}
		return dropped;
	}

	private static List<TestRunSchemaName> unheldSchemasOlderThan(Connection connection, Instant cutoff)
			throws SQLException {
		List<TestRunSchemaName> stale = new ArrayList<>();
		try (PreparedStatement statement = connection.prepareStatement(UNHELD_SCHEMAS_OF_THIS_LOGIN);
				ResultSet result = statement.executeQuery()) {
			while (result.next()) {
				Optional<TestRunSchemaName> name = TestRunSchemaName.parse(result.getString("nspname"));
				if (name.isPresent() && isBefore(result.getString("created_at"), cutoff)) {
					stale.add(name.get());
				}
			}
		}
		return stale;
	}

	private static boolean isBefore(String createdAtComment, Instant cutoff) {
		try {
			return createdAtComment != null && Instant.parse(createdAtComment).isBefore(cutoff);
		}
		catch (DateTimeParseException unreadable) {
			return false;
		}
	}

	private static void drop(Connection connection, TestRunSchemaName name) throws SQLException {
		try (Statement statement = connection.createStatement()) {
			statement.execute("DROP SCHEMA IF EXISTS " + identifier(name) + " CASCADE");
		}
	}

	/** DDL cannot bind parameters, so names and values are quoted as PostgreSQL quotes them. */
	private static String identifier(TestRunSchemaName name) {
		return '"' + name.value().replace("\"", "\"\"") + '"';
	}

	private static String literal(String value) {
		return "'" + value.replace("'", "''") + "'";
	}
}
