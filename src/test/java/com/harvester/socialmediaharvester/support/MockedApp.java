package com.harvester.socialmediaharvester.support;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.slf4j.LoggerFactory;

import com.harvester.socialmediaharvester.model.Role;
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
	private static final String EMAIL_SUFFIX = "_EMAIL";
	private static final String USERNAME_SUFFIX = "_USERNAME";
	private static final String PASSWORD_SUFFIX = "_PASSWORD";
	private static final String VARIABLE_PREFIX = "HARVESTER_";
	/** The Admin's account, as the app reads it from {@code HARVESTER_FIRST_ADMIN_<FIELD>}. */
	private static final String FIRST_ADMIN = "FIRST_ADMIN";
	private static final String DATABASE_USER = "harvester_mocked";
	private static final int SECRET_BYTES = 18;
	private static final SecureRandom RANDOM = new SecureRandom();

	private MockedApp() {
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
		// The launcher's own steps are not news; their warnings and failures still show.
		((Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME)).setLevel(Level.WARN);
		System.exit(run(parsed.get()));
	}

	/**
	 * The sign-in file's {@code <X>_EMAIL}, {@code _USERNAME} and {@code _PASSWORD} per account, in order: the Admin's
	 * {@code HARVESTER_FIRST_ADMIN_}, as the app reads it, the others' {@code HARVESTER_<ROLE>_}.
	 */
	static Map<String, String> signInVariables(Map<Role, SmokeSeed.Account> accounts) {
		Map<String, String> variables = new LinkedHashMap<>();
		accounts.forEach((role, account) -> {
			variables.put(signInVariable(role, EMAIL_SUFFIX), account.email());
			variables.put(signInVariable(role, USERNAME_SUFFIX), account.username());
			variables.put(signInVariable(role, PASSWORD_SUFFIX), account.password());
		});
		return variables;
	}

	private static String signInVariable(Role role, String suffix) {
		return VARIABLE_PREFIX + (role == Role.ADMIN ? FIRST_ADMIN : role.name()) + suffix;
	}

	/** Starts everything, then waits; gives the exit code for the app stopping by itself. */
	static int run(Arguments arguments) throws InterruptedException {
		StopOnShutdown stops = new StopOnShutdown();
		Runtime.getRuntime().addShutdownHook(new Thread(stops::stopAll, "stop-mocked-app"));
		try {
			return runUntilStopped(arguments, stops);
		}
		catch (RuntimeException failure) {
			if (stops.stopping()) {
				return 1;
			}
			throw failure;
		}
	}

	private static int runUntilStopped(Arguments arguments, StopOnShutdown stops) throws InterruptedException {
		Login login = new Login(DATABASE_USER, randomSecret());
		ThrowawayPostgres database = stops.start(
				() -> ThrowawayPostgres.start(Location.configured(), TestJvm.current(), login),
				ThrowawayPostgres::stop);
		Map<String, String> environment = Map.of(Login.USER_VARIABLE, login.user(),
				Login.PASSWORD_VARIABLE, login.password(), signInVariable(Role.ADMIN, PASSWORD_SUFFIX), randomSecret());
		Path work = arguments.work();
		Path requestLog = work.resolve(PLATFORM_REQUEST_LOG).toAbsolutePath();
		AppFromJar app = stops.start(() -> AppFromJar.launch(arguments.jar(), work, arguments.config(), database,
				RandomTestRunSchemaName.next(), environment, new PlatformRequestLog(requestLog)), AppFromJar::close);
		app.awaitHealthy();

		Map<String, String> signIn = signInVariables(arguments.seed() ? SmokeSeed.seed(app).accounts()
				: Map.of(Role.ADMIN, SmokeSeed.Account.of(app.firstAdmin())));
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
		String accounts = signInVariables.stream()
				.filter(name -> name.endsWith(EMAIL_SUFFIX))
				.map(name -> name + ", " + USERNAME_SUFFIX + " and " + PASSWORD_SUFFIX)
				.collect(Collectors.joining("; "));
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
