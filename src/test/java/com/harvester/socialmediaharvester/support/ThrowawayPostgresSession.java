package com.harvester.socialmediaharvester.support;

import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

/**
 * Starts this JVM's {@link ThrowawayPostgres} before any test or context, so application-test.yml can read its port.
 * Registered in {@code META-INF/services}; the server stays up until the JVM exits.
 */
public class ThrowawayPostgresSession implements LauncherSessionListener {

	/**
	 * Every JVM checks the install, so a missing one fails at once; only JVMs that run tests start a server.
	 * With several forks Surefire also opens a session in Maven's JVM, which runs no tests and lacks the property.
	 */
	@Override
	public void launcherSessionOpened(LauncherSession session) {
		ThrowawayPostgres.checkInstalled();
		if (ThrowawayPostgres.startsAServer()) {
			ThrowawayPostgres.thisJvm();
		}
	}
}
