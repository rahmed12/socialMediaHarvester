package com.harvester.socialmediaharvester.support;

import java.security.SecureRandom;
import java.util.HexFormat;

import com.harvester.socialmediaharvester.config.TestRunSchemaName;

/** Makes new test run schema names; only tests create them, so this stays out of the app (ADR 0013). */
public final class TestRunSchemaNames {

	private static final int RANDOM_ID_BYTES = 6;
	private static final SecureRandom RANDOM = new SecureRandom();

	private TestRunSchemaNames() {
	}

	public static TestRunSchemaName random() {
		byte[] id = new byte[RANDOM_ID_BYTES];
		RANDOM.nextBytes(id);
		return new TestRunSchemaName(TestRunSchemaName.PREFIX + HexFormat.of().formatHex(id));
	}
}
