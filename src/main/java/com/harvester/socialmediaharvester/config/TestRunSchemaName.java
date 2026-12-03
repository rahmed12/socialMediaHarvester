package com.harvester.socialmediaharvester.config;

import java.util.Optional;
import java.util.regex.Pattern;

/** The name of one test run's own schema in harvester_test, {@code test_<random id>}: ADR 0013. */
public record TestRunSchemaName(String value) {

	/** The setting the test profile reads this run's schema name from. */
	public static final String PROPERTY = "harvester.test-schema";

	/** What every test run schema name starts with; the rest is the run's random id. */
	public static final String PREFIX = "test_";
	private static final Pattern FORMAT = Pattern.compile(PREFIX + "[a-z0-9]+");

	public TestRunSchemaName {
		if (value == null || !FORMAT.matcher(value).matches()) {
			throw new IllegalArgumentException("Not a test run schema name: " + value);
		}
	}

	/** The name, if the schema is one a test run created. */
	public static Optional<TestRunSchemaName> parse(String schemaName) {
		return Optional.ofNullable(schemaName)
				.filter(name -> FORMAT.matcher(name).matches())
				.map(TestRunSchemaName::new);
	}

	@Override
	public String toString() {
		return value;
	}
}
