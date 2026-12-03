package com.harvester.socialmediaharvester.support;

import java.security.SecureRandom;
import java.util.HexFormat;

import com.harvester.socialmediaharvester.config.TestRunSchemaName;

/** New test run schema names: the app only checks these names, so making them stays out of the jar (#68). */
public final class RandomTestRunSchemaName {

	private static final int RANDOM_ID_BYTES = 6;
	private static final SecureRandom RANDOM = new SecureRandom();

	private RandomTestRunSchemaName() {
	}

	public static TestRunSchemaName next() {
		byte[] id = new byte[RANDOM_ID_BYTES];
		RANDOM.nextBytes(id);
		return new TestRunSchemaName(TestRunSchemaName.NAME_PREFIX + HexFormat.of().formatHex(id));
	}
}
