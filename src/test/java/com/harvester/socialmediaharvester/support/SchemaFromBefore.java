package com.harvester.socialmediaharvester.support;

import java.time.Instant;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;

/**
 * A throwaway schema migrated only up to a past version, so a test can add rows in the old shape, upgrade it to the
 * latest migration and read what the upgrade made of them. JDBC, on the JUnit thread.
 */
public final class SchemaFromBefore implements AutoCloseable {

	private final DataSource dataSource;
	private final TestSchema schema;

	private SchemaFromBefore(DataSource dataSource, TestSchema schema) {
		this.dataSource = dataSource;
		this.schema = schema;
	}

	/** Opens a new schema and runs the app's migrations on it up to and including {@code lastVersion}. */
	public static SchemaFromBefore migratedTo(Flyway appFlyway, String lastVersion) {
		DataSource dataSource = appFlyway.getConfiguration().getDataSource();
		SchemaFromBefore before = new SchemaFromBefore(dataSource,
				TestSchema.open(dataSource, RandomTestRunSchemaName.next(), Instant.now()));
		before.flyway().target(lastVersion).load().migrate();
		return before;
	}

	/** Runs every migration after the past version. */
	public void upgradeToLatest() {
		flyway().load().migrate();
	}

	public DataSource dataSource() {
		return dataSource;
	}

	/** The table's name in this schema, quoted for SQL. */
	public String table(String table) {
		return '"' + schema.name().value() + "\"." + table;
	}

	/** Drops the schema. */
	@Override
	public void close() {
		schema.close();
	}

	private FluentConfiguration flyway() {
		return Flyway.configure().dataSource(dataSource).schemas(schema.name().value());
	}
}
