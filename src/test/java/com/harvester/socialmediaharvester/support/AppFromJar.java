package com.harvester.socialmediaharvester.support;

import static com.harvester.socialmediaharvester.support.YamlPropertySourceFactory.TEST_CONFIG;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.springframework.core.io.ClassPathResource;

import com.harvester.socialmediaharvester.config.AlertProperties;
import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.config.SchedulerProperties;
import com.harvester.socialmediaharvester.config.TestRunSchemaName;

/**
 * The packaged app from its jar on a {@link ThrowawayPostgres} schema, every Platform API on a {@link PlatformApiStub}.
 * The jar holds no {@code application-test.yml}, so the launcher adds a folder with only that file to its class path.
 */
public final class AppFromJar implements AutoCloseable {

	private static final String LAUNCHER = "org.springframework.boot.loader.launch.PropertiesLauncher";
	private static final Duration STARTUP_LIMIT = Duration.ofMinutes(2);
	/**
	 * Variables, in Spring's relaxed form, that would win over application-test.yml and could point the app at a real
	 * Platform: settings, Spring Boot's own (JSON, config files, profiles), the loader's, and JVM options.
	 */
	private static final List<String> OVERRIDING_PREFIXES = List.of("HARVESTER_", "SPRING_", "LOADER_");
	private static final List<String> OVERRIDING_VARIABLES = List.of("PORT", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS",
			"_JAVA_OPTIONS");

	private final PlatformApiStub platformApi;
	private final Process process;
	private final String baseUrl;
	private final Path log;
	private final JarSettings settings;

	private AppFromJar(PlatformApiStub platformApi, Process process, String baseUrl, Path log, JarSettings settings) {
		this.platformApi = platformApi;
		this.process = process;
		this.baseUrl = baseUrl;
		this.log = log;
		this.settings = settings;
	}

	/** Starts the jar and waits until {@code /actuator/health} answers. */
	public static AppFromJar start(Path jar, Path workDirectory) {
		ThrowawayPostgres database = ThrowawayPostgres.thisJvm();
		Path config = workDirectory.resolve(TEST_CONFIG);
		try {
			Files.createDirectories(workDirectory);
			Files.copy(new ClassPathResource(TEST_CONFIG).getInputStream(), config,
					StandardCopyOption.REPLACE_EXISTING);
		}
		catch (IOException failure) {
			throw new UncheckedIOException("Could not copy " + TEST_CONFIG + " to " + workDirectory, failure);
		}
		TestSchema.openThisRun(new JarSettings(config, Map.of(), Map.of()).dataSource(), Clock.systemUTC());
		AppFromJar app = launch(jar, workDirectory, config, database, TestSchema.thisRunName(), Map.of(),
				PlatformApiStub.Listener.NONE);
		app.awaitHealthy();
		return app;
	}

	/**
	 * Starts the jar with {@code config} as its application-test.yml, on {@code schema} on {@code database}, plus
	 * {@code environment}, its stub telling {@code platformRequests}; returns without waiting for it to answer.
	 */
	static AppFromJar launch(Path jar, Path workDirectory, Path config, ThrowawayPostgres database,
			TestRunSchemaName schema, Map<String, String> environment, PlatformApiStub.Listener platformRequests) {
		PlatformApiStub platformApi = new PlatformApiStub(platformRequests);
		try {
			Path configFolder = Files.createDirectories(workDirectory.resolve("config"));
			Files.copy(config, configFolder.resolve(TEST_CONFIG), StandardCopyOption.REPLACE_EXISTING);
			Path log = workDirectory.resolve("app.log");
			Map<String, String> arguments = arguments(database, schema, platformApi, freePort());
			ProcessBuilder launch = new ProcessBuilder(command(jar, configFolder, arguments))
					.redirectErrorStream(true).redirectOutput(log.toFile());
			launch.environment().keySet().removeIf(AppFromJar::overridesTheTestProfile);
			launch.environment().putAll(environment);
			return new AppFromJar(platformApi, launch.start(),
					"http://localhost:" + arguments.get("server.port"), log,
					new JarSettings(configFolder.resolve(TEST_CONFIG), arguments, environment));
		}
		catch (IOException failure) {
			platformApi.close();
			throw new UncheckedIOException("Could not start the app from " + jar, failure);
		}
	}

	/** Whether this JVM's environment variable would win over application-test.yml in the app's process. */
	static boolean overridesTheTestProfile(String variable) {
		String relaxed = variable.toUpperCase(Locale.ROOT).replace('.', '_').replace('-', '_');
		return OVERRIDING_VARIABLES.contains(relaxed) || OVERRIDING_PREFIXES.stream().anyMatch(relaxed::startsWith);
	}

	public String baseUrl() {
		return baseUrl;
	}

	/** The Platform APIs the app calls; queue their answers before the app needs them. */
	public PlatformApiStub platformApi() {
		return platformApi;
	}

	/** The app's own output. */
	public Path log() {
		return log;
	}

	/** The first Admin the app creates at startup, from the test profile. */
	public FirstAdminProperties firstAdmin() {
		return settings.firstAdmin();
	}

	/** Waits until the app's process ends, and gives its exit code. */
	int awaitExit() throws InterruptedException {
		return process.waitFor();
	}

	/** Stops the app and the stub; this run's schema is dropped when the JVM exits. */
	@Override
	public void close() {
		process.destroy();
		try {
			if (!process.waitFor(30, TimeUnit.SECONDS)) {
				process.destroyForcibly();
			}
		}
		catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			process.destroyForcibly();
		}
		platformApi.close();
	}

	private static List<String> command(Path jar, Path configFolder, Map<String, String> arguments) {
		String java = ProcessHandle.current().info().command().orElse("java");
		// UTC, like the test JVMs (pom.xml): the database refuses a zone name its tz database lacks.
		List<String> command = new ArrayList<>(List.of(java, "-Duser.timezone=UTC", "-cp", jar.toString(),
				"-Dloader.path=" + configFolder, LAUNCHER));
		arguments.forEach((key, value) -> command.add("--" + key + "=" + value));
		return command;
	}

	private static Map<String, String> arguments(ThrowawayPostgres database, TestRunSchemaName schema,
			PlatformApiStub platformApi, int port) {
		return Map.of("spring.profiles.active", "test",
				ThrowawayPostgres.HOST_PROPERTY, database.host(),
				ThrowawayPostgres.PORT_PROPERTY, String.valueOf(database.port()),
				TestRunSchemaName.PROPERTY, schema.value(),
				PlatformApiStubInitializer.BASE_URL, platformApi.baseUrl(),
				"server.port", String.valueOf(port),
				// Manual Runs wait in the queue for the scheduler, which the test profile switches off.
				SchedulerProperties.PREFIX + ".enabled", "true",
				SchedulerProperties.PREFIX + ".wake-up-interval-seconds", "1",
				// Alerts are raised by their timer, which the test profile also switches off.
				AlertProperties.PREFIX + ".timer-enabled", "true",
				AlertProperties.PREFIX + ".check-interval-millis", "1000");
	}

	/** Waits until {@code /actuator/health} answers; stops the app and the stub if it does not. */
	void awaitHealthy() {
		HttpClient client = HttpClient.newHttpClient();
		HttpRequest health = HttpRequest.newBuilder(URI.create(baseUrl + "/actuator/health"))
				.timeout(Duration.ofSeconds(5)).build();
		Instant giveUp = Instant.now().plus(STARTUP_LIMIT);
		while (Instant.now().isBefore(giveUp)) {
			if (!process.isAlive()) {
				close();
				throw new IllegalStateException("The app stopped during startup; see " + log);
			}
			try {
				if (client.send(health, HttpResponse.BodyHandlers.discarding()).statusCode() == 200) {
					return;
				}
			}
			catch (IOException notListeningYet) {
				// Still starting.
			}
			catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				break;
			}
			pause();
		}
		close();
		throw new IllegalStateException("The app did not become healthy within " + STARTUP_LIMIT + "; see " + log);
	}

	private static void pause() {
		try {
			Thread.sleep(500);
		}
		catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
		}
	}

	private static int freePort() throws IOException {
		try (ServerSocket socket = new ServerSocket(0)) {
			return socket.getLocalPort();
		}
	}
}
