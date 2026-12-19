package com.harvester.socialmediaharvester.support;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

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
	static final String PLATFORM_REQUEST_LOG = "platform-requests.log";
	private static final String EMAIL = "_EMAIL";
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

	/**
	 * The app's jar, the application-test.yml to run it with, and a folder of its own to work in; with {@code seed},
	 * the smoke tests' data is added once it answers.
	 */
	record Arguments(Path jar, Path config, Path work, boolean seed) {

		static final String USAGE = "Usage: MockedApp [--seed] <jar> <application-test.yml> <work folder>";

		/** Empty for anything but {@code [--seed] <jar> <application-test.yml> <work folder>}. */
		static Optional<Arguments> parse(String[] args) {
			boolean seed = args.length == 4 && "--seed".equals(args[0]);
			if (args.length != 3 && !seed) {
				return Optional.empty();
			}
			int first = seed ? 1 : 0;
			return Optional.of(new Arguments(Path.of(args[first]), Path.of(args[first + 1]), Path.of(args[first + 2]),
					seed));
		}
	}

	public static void main(String[] args) throws InterruptedException {
		Optional<Arguments> parsed = Arguments.parse(args);
		if (parsed.isEmpty()) {
			System.err.println(Arguments.USAGE);
			System.exit(2);
		}
		Arguments arguments = parsed.get();
		// The launcher's own steps are not news; their warnings and failures still show.
		((Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME)).setLevel(Level.WARN);
		AfterStart afterStart = arguments.seed()
				? (baseUrl, platformApi, adminEmail, adminPassword) -> seededAccounts(
						SmokeSeed.seed(baseUrl, platformApi, adminEmail, adminPassword))
				: AfterStart.NOTHING;
		System.exit(run(arguments.jar(), arguments.config(), arguments.work(), afterStart));
	}

	/**
	 * The sign-in variables for {@link SmokeSeed}'s Viewer and Operator, named like the first Admin's:
	 * {@code HARVESTER_VIEWER_EMAIL}, {@code _USERNAME} and {@code _PASSWORD}, then the Operator's.
	 */
	static Map<String, String> seededAccounts(Map<String, Object> seed) {
		Map<?, ?> accounts = (Map<?, ?>) seed.get("accounts");
		Map<String, String> variables = new LinkedHashMap<>();
		for (String role : List.of("VIEWER", "OPERATOR")) {
			Map<?, ?> account = (Map<?, ?>) accounts.get(role);
			for (String field : List.of("email", "username", "password")) {
				variables.put("HARVESTER_" + role + "_" + field.toUpperCase(Locale.ROOT), (String) account.get(field));
			}
		}
		return variables;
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
		Path requestLog = work.resolve(PLATFORM_REQUEST_LOG).toAbsolutePath();
		AppFromJar app = stops.start(() -> AppFromJar.launch(jar, work, config, database,
				RandomTestRunSchemaName.next(), environment, new PlatformRequestLog(requestLog)), AppFromJar::close);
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
		startedLines(app.baseUrl(), app.platformApi().baseUrl(), requestLog, signInFile, signIn.keySet())
				.forEach(System.out::println);

		int exitCode = app.awaitExit();
		if (!stops.stopping()) {
			System.err.println("The app stopped by itself (exit code " + exitCode + "); its output: " + app.log());
		}
		return 1;
	}

	/**
	 * What the user is told once the app answers: never a password, only the names of the sign-in file's variables,
	 * an account's {@code <X>_EMAIL}, {@code _USERNAME} and {@code _PASSWORD} each.
	 */
	static List<String> startedLines(String appUrl, String platformApiUrl, Path platformRequestLog, Path signInFile,
			Collection<String> signInVariables) {
		String accounts = signInVariables.stream().filter(name -> name.endsWith(EMAIL))
				.map(name -> name + ", _USERNAME and _PASSWORD").collect(Collectors.joining("; "));
		return List.of("App: " + appUrl,
				"Platform APIs: mock at " + platformApiUrl,
				"Platform API requests: " + platformRequestLog,
				"Sign-in: source " + signInFile + " (" + accounts + ")",
				"Running until stopped (Ctrl+C).");
	}

	/** Hex, so it needs no quoting anywhere it goes, and long enough for the password rules. */
	private static String randomSecret() {
		byte[] secret = new byte[SECRET_BYTES];
		RANDOM.nextBytes(secret);
		return HexFormat.of().formatHex(secret);
	}
}
