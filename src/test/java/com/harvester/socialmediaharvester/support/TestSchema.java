package com.harvester.socialmediaharvester.support;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One test run's own schema in harvester_test, named {@code test_<random id>}, so runs started side by side (two
 * agents, or {@code verify} beside a single test class) never touch each other's tables: ADR 0013. Flyway migrates
 * into it and every connection of the run has it as its {@code search_path}; it is dropped when the run ends.
 *
 * <p>While open, a schema is held by a lease: one connection whose {@code application_name} is the schema's name.
 * A run that was killed leaves its schema without a lease, and the next run to start drops it once it is
 * {@link #STALE_AFTER} old. Its creation time is the schema's comment. Runs on the JUnit thread, so JDBC is fine.
 */
public final class TestSchema implements AutoCloseable {

	/** Long enough that no live run, even a slow {@code verify}, is ever older. */
	static final Duration STALE_AFTER = Duration.ofHours(3);

	/** The setting the test profile's YAML reads this run's schema name from. */
	static final String PROPERTY = "harvester.test-schema";

	private static final String PREFIX = "test_";
	private static final Logger log = LoggerFactory.getLogger(TestSchema.class);
	private static final SecureRandom RANDOM = new SecureRandom();
	private static final String THIS_RUN_NAME = randomName();

	private static TestSchema thisRun;

	private final DataSource dataSource;
	private final String name;
	private final Connection lease;

	private TestSchema(DataSource dataSource, String name, Connection lease) {
		this.dataSource = dataSource;
		this.name = name;
		this.lease = lease;
	}

	/** This run's schema name, the same for every test context in the JVM. */
	public static String thisRunName() {
		return THIS_RUN_NAME;
	}

	/**
	 * Drops stale schemas, then creates this run's own and drops it again when the JVM exits. Later calls do
	 * nothing, so only the first test context to start does this.
	 */
	static synchronized void openThisRun(DataSource dataSource) {
		if (thisRun != null) {
			return;
		}
		dropStale(dataSource, Instant.now());
		thisRun = open(dataSource, THIS_RUN_NAME, Instant.now());
		Runtime.getRuntime().addShutdownHook(new Thread(thisRun::close, "drop-" + THIS_RUN_NAME));
	}

	static String randomName() {
		byte[] id = new byte[6];
		RANDOM.nextBytes(id);
		return PREFIX + HexFormat.of().formatHex(id);
	}

	/** Takes the lease on a new schema, created at {@code createdAt}, and creates it. */
	static TestSchema open(DataSource dataSource, String name, Instant createdAt) {
		try {
			Connection lease = dataSource.getConnection();
			try (Statement statement = lease.createStatement()) {
				statement.execute("SET application_name = '" + name + "'");
				lease.setAutoCommit(false);
				statement.execute("CREATE SCHEMA " + name);
				statement.execute("COMMENT ON SCHEMA " + name + " IS '" + createdAt + "'");
				lease.commit();
				lease.setAutoCommit(true);
			}
			return new TestSchema(dataSource, name, lease);
		}
		catch (SQLException failure) {
			throw new IllegalStateException("Could not create test schema " + name, failure);
		}
	}

	String name() {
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
		try (Connection connection = lease.isClosed() ? dataSource.getConnection() : lease;
				Statement statement = connection.createStatement()) {
			statement.execute("DROP SCHEMA IF EXISTS " + name + " CASCADE");
		}
		catch (SQLException failure) {
			log.warn("Could not drop test schema {}; a later run drops it once it is stale", name, failure);
		}
	}

	/**
	 * Drops every {@code test_*} schema the test login owns that is older than {@link #STALE_AFTER} and held by no
	 * open connection. A schema whose age cannot be read is kept. Returns the names dropped.
	 */
	static List<String> dropStale(DataSource dataSource, Instant now) {
		List<String> dropped = new ArrayList<>();
		try (Connection connection = dataSource.getConnection()) {
			for (String name : unheldSchemasOlderThan(connection, now.minus(STALE_AFTER))) {
				try (Statement statement = connection.createStatement()) {
					statement.execute("DROP SCHEMA IF EXISTS " + name + " CASCADE");
					dropped.add(name);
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

	private static List<String> unheldSchemasOlderThan(Connection connection, Instant cutoff) throws SQLException {
		String query = """
				SELECT n.nspname, obj_description(n.oid, 'pg_namespace') AS created_at
				FROM pg_namespace n
				WHERE n.nspname LIKE 'test\\_%'
				  AND pg_get_userbyid(n.nspowner) = current_user
				  AND NOT EXISTS (SELECT 1 FROM pg_stat_activity a
				                  WHERE a.datname = current_database() AND a.application_name = n.nspname)
				""";
		List<String> stale = new ArrayList<>();
		try (PreparedStatement statement = connection.prepareStatement(query);
				ResultSet result = statement.executeQuery()) {
			while (result.next()) {
				String name = result.getString("nspname");
				if (createdAt(result.getString("created_at")).filter(created -> created.isBefore(cutoff)).isPresent()
						&& name.matches(PREFIX + "[a-z0-9]+")) {
					stale.add(name);
				}
			}
		}
		return stale;
	}

	private static Optional<Instant> createdAt(String comment) {
		try {
			return Optional.ofNullable(comment).map(Instant::parse);
		}
		catch (DateTimeParseException unreadable) {
			return Optional.empty();
		}
	}
}
