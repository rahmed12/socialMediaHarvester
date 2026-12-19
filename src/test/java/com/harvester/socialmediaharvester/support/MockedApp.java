package com.harvester.socialmediaharvester.support;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.LoggerFactory;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.support.ThrowawayPostgres.Location;
import com.harvester.socialmediaharvester.support.ThrowawayPostgres.Login;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;

/**
 * {@code scripts/start-mocked-app-for-agents}'s app from its jar: own {@link ThrowawayPostgres}, Platform APIs on
 * the stub, a random first Admin password in a file to source. Runs until stopped, then stops the app and database.
 */
public final class MockedApp {

	static final String SIGN_IN_FILE = "sign-in.env";
	private static final String DATABASE_USER = "harvester_mocked";
	private static final int SECRET_BYTES = 18;
	private static final SecureRandom RANDOM = new SecureRandom();

	private MockedApp() {
	}

	/**
	 * What runs once the app answers, before its lines are printed, such as seeding its data; gives more variables
	 * for the sign-in file, such as other accounts' passwords.
	 */
	@FunctionalInterface
	interface AfterStart {

		AfterStart NOTHING = (baseUrl, platformApi, adminEmail, adminPassword) -> Map.of();

		Map<String, String> run(String baseUrl, PlatformApiStub platformApi, String adminEmail, String adminPassword)
				throws InterruptedException;
	}

	/** Arguments: the app's jar, the application-test.yml to run it with, and a folder of its own to work in. */
	public static void main(String[] args) throws InterruptedException {
		if (args.length != 3) {
			System.err.println("Usage: MockedApp <jar> <application-test.yml> <work folder>");
			System.exit(2);
		}
		// The launcher's own steps are not news; their warnings and failures still show.
		((Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME)).setLevel(Level.WARN);
		System.exit(run(Path.of(args[0]), Path.of(args[1]), Path.of(args[2]), AfterStart.NOTHING));
	}

	/** Starts everything, then waits; gives the exit code for the app stopping by itself. */
	static int run(Path jar, Path config, Path work, AfterStart afterStart) throws InterruptedException {
		Stops stops = new Stops();
		Runtime.getRuntime().addShutdownHook(new Thread(stops::stopAll, "stop-mocked-app"));
		try {
			return runUntilStopped(jar, config, work, afterStart, stops);
		}
		catch (RuntimeException failure) {
			if (stops.stopping()) {
				return 1;
			}
			throw failure;
		}
	}

	private static int runUntilStopped(Path jar, Path config, Path work, AfterStart afterStart, Stops stops)
			throws InterruptedException {
		Login login = new Login(DATABASE_USER, randomSecret());
		ThrowawayPostgres database = stops.start(
				() -> ThrowawayPostgres.start(Location.configured(), TestJvm.current(), login),
				ThrowawayPostgres::stop);
		Map<String, String> environment = Map.of(Login.USER_VARIABLE, login.user(),
				Login.PASSWORD_VARIABLE, login.password(), "HARVESTER_FIRST_ADMIN_PASSWORD", randomSecret());
		AppFromJar app = stops.start(() -> AppFromJar.launch(jar, work, config, database,
				RandomTestRunSchemaName.next(), environment), AppFromJar::close);
		app.awaitHealthy();

		FirstAdminProperties firstAdmin = app.firstAdmin();
		Map<String, String> signIn = new LinkedHashMap<>();
		signIn.put("HARVESTER_FIRST_ADMIN_EMAIL", firstAdmin.email());
		signIn.put("HARVESTER_FIRST_ADMIN_USERNAME", firstAdmin.username());
		signIn.put("HARVESTER_FIRST_ADMIN_PASSWORD", firstAdmin.password().reveal());
		signIn.putAll(afterStart.run(app.baseUrl(), app.platformApi(), firstAdmin.email(),
				firstAdmin.password().reveal()));
		Path signInFile = work.resolve(SIGN_IN_FILE).toAbsolutePath();
		SignInFile.write(signInFile, signIn);
		startedLines(app.baseUrl(), app.platformApi().baseUrl(), signInFile).forEach(System.out::println);

		int exitCode = app.awaitExit();
		if (!stops.stopping()) {
			System.err.println("The app stopped by itself (exit code " + exitCode + "); its output: " + app.log());
		}
		return 1;
	}

	/** What the user is told once the app answers; never a password. */
	static List<String> startedLines(String appUrl, String platformApiUrl, Path signInFile) {
		return List.of("App: " + appUrl,
				"Platform APIs: mock at " + platformApiUrl,
				"Sign-in: source " + signInFile + " (HARVESTER_FIRST_ADMIN_EMAIL, _USERNAME and _PASSWORD)",
				"Running until stopped (Ctrl+C).");
	}

	/** Hex, so it needs no quoting anywhere it goes, and long enough for the password rules. */
	private static String randomSecret() {
		byte[] secret = new byte[SECRET_BYTES];
		RANDOM.nextBytes(secret);
		return HexFormat.of().formatHex(secret);
	}
}
