package com.harvester.socialmediaharvester.support;

import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

/**
 * Starts this test JVM's {@link ThrowawayPostgres} before any test or Spring context, so application-test.yml can
 * read its host and port. Registered in {@code META-INF/services}, so Surefire's and Failsafe's JVMs and IDEs all
 * pick it up. The server stays up for later sessions in the same JVM and stops when the JVM exits.
 */
public class ThrowawayPostgresSession implements LauncherSessionListener {

	@Override
	public void launcherSessionOpened(LauncherSession session) {
		if (isMavensOwnJvm()) {
			ThrowawayPostgres.checkInstalled();
			return;
		}
		ThrowawayPostgres.thisJvm();
	}

	/**
	 * With more than one fork Surefire also opens a session in Maven's JVM, which runs no tests: it only checks the
	 * install there, so a missing one still fails the build at once.
	 */
	private static boolean isMavensOwnJvm() {
		return System.getProperty("maven.home") != null;
	}
}
