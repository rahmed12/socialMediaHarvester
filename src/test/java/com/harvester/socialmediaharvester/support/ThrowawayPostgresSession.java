package com.harvester.socialmediaharvester.support;

import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

/**
 * Starts this test JVM's {@link ThrowawayPostgres} before any test or Spring context, so application-test.yml can
 * read its host and port. Registered in {@code META-INF/services}. The server stays up for later sessions in the
 * same JVM and stops when the JVM exits.
 */
public class ThrowawayPostgresSession implements LauncherSessionListener {

	/**
	 * Every JVM checks the install, so a missing one fails the build at once. Only JVMs that Surefire or Failsafe
	 * runs tests in start a server: with more than one fork Surefire also opens a session in Maven's own JVM, which
	 * runs no tests and does not get the property.
	 */
	@Override
	public void launcherSessionOpened(LauncherSession session) {
		ThrowawayPostgres.checkInstalled();
		if (ThrowawayPostgres.startsAServer()) {
			ThrowawayPostgres.thisJvm();
		}
	}
}
