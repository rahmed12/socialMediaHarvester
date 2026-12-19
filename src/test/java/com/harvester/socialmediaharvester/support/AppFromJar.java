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
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;

import com.harvester.socialmediaharvester.config.AlertProperties;
import com.harvester.socialmediaharvester.config.DatabaseProperties;
import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.config.SchedulerProperties;
import com.harvester.socialmediaharvester.config.TestRunSchemaName;

/**
 * The packaged app run from its jar on this run's {@link TestSchema} and a {@link PlatformApiStub}. Blocking.
 * The jar holds no {@code application-test.yml}, so the launcher adds a folder with only that file to its class path.
 */
public final class AppFromJar implements AutoCloseable {

	private static final String LAUNCHER = "org.springframework.boot.loader.launch.PropertiesLauncher";
	private static final Duration STARTUP_LIMIT = Duration.ofMinutes(2);
	/** Variables that would win over application-test.yml in the app's process. */
	private static final List<String> OVERRIDING_VARIABLES = Stream.concat(
			Stream.of("SPRING_PROFILES_ACTIVE", "PORT", "HARVESTER_FIRST_ADMIN_EMAIL", "HARVESTER_FIRST_ADMIN_USERNAME",
					"HARVESTER_FIRST_ADMIN_PASSWORD", "HARVESTER_PUBLIC_URL", "SPRING_FLYWAY_LOCATIONS"),
			ProfileEnvironment.DATABASE_ADDRESS_VARIABLES.stream()).toList();

	private final PlatformApiStub platformApi;
	private final Process process;
	private final String baseUrl;
	private final Path log;
	private final StandardEnvironment testSettings;

	private AppFromJar(PlatformApiStub platformApi, Process process, String baseUrl, Path log,
			StandardEnvironment testSettings) {
		this.platformApi = platformApi;
		this.process = process;
		this.baseUrl = baseUrl;
		this.log = log;
		this.testSettings = testSettings;
	}

	/** Starts the jar and waits until {@code /actuator/health} answers. */
	public static AppFromJar start(Path jar, Path workDirectory) {
		StandardEnvironment testSettings = testSettings();
		TestSchema.openThisRun(dataSource(testSettings), Clock.systemUTC());
		PlatformApiStub platformApi = new PlatformApiStub();
		try {
			Path configFolder = Files.createDirectories(workDirectory.resolve("config"));
			Files.copy(new ClassPathResource(TEST_CONFIG).getInputStream(), configFolder.resolve(TEST_CONFIG),
					StandardCopyOption.REPLACE_EXISTING);
			Path log = workDirectory.resolve("app.log");
			int port = freePort();
			ProcessBuilder launch = new ProcessBuilder(command(jar, configFolder, port, platformApi))
					.redirectErrorStream(true).redirectOutput(log.toFile());
			OVERRIDING_VARIABLES.forEach(launch.environment()::remove);
			AppFromJar app = new AppFromJar(platformApi, launch.start(), "http://localhost:" + port, log,
					testSettings);
			app.awaitHealthy();
			return app;
		}
		catch (IOException failure) {
			platformApi.close();
			throw new UncheckedIOException("Could not start the app from " + jar, failure);
		}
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
		return Binder.get(testSettings).bindOrCreate(FirstAdminProperties.PREFIX, FirstAdminProperties.class);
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

	private static List<String> command(Path jar, Path configFolder, int port, PlatformApiStub platformApi) {
		String java = ProcessHandle.current().info().command().orElse("java");
		// UTC, like the test JVMs (pom.xml): the database refuses a zone name its tz database lacks.
		List<String> command = new ArrayList<>(List.of(java, "-Duser.timezone=UTC", "-cp", jar.toString(),
				"-Dloader.path=" + configFolder, LAUNCHER));
		ThrowawayPostgres database = ThrowawayPostgres.thisJvm();
		Map.of("spring.profiles.active", "test",
				ThrowawayPostgres.HOST_PROPERTY, database.host(),
				ThrowawayPostgres.PORT_PROPERTY, String.valueOf(database.port()),
				TestRunSchemaName.PROPERTY, TestSchema.thisRunName().value(),
				PlatformApiStubInitializer.BASE_URL, platformApi.baseUrl(),
				"server.port", String.valueOf(port),
				// Manual Runs wait in the queue for the scheduler, which the test profile switches off.
				SchedulerProperties.PREFIX + ".enabled", "true",
				SchedulerProperties.PREFIX + ".wake-up-interval-seconds", "1",
				// Alerts are raised by their timer, which the test profile also switches off.
				AlertProperties.PREFIX + ".timer-enabled", "true",
				AlertProperties.PREFIX + ".check-interval-millis", "1000")
				.forEach((key, value) -> command.add("--" + key + "=" + value));
		return command;
	}

	private void awaitHealthy() {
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

	/**
	 * application-test.yml as the app reads it: ahead of the environment, whose overriding variables the app process
	 * does not get, with its login variables filled in from the environment and this test JVM's server.
	 */
	private static StandardEnvironment testSettings() {
		StandardEnvironment environment = new StandardEnvironment();
		try {
			environment.getPropertySources().addFirst(new YamlPropertySourceFactory().createPropertySource(TEST_CONFIG,
					new EncodedResource(new ClassPathResource(TEST_CONFIG))));
		}
		catch (IOException failure) {
			throw new UncheckedIOException("Could not read " + TEST_CONFIG, failure);
		}
		return environment;
	}

	/** The test login on harvester_test on this test JVM's server; its values are never printed. */
	private static PGSimpleDataSource dataSource(StandardEnvironment settings) {
		DatabaseProperties database;
		String user;
		try {
			database = Binder.get(settings).bindOrCreate(DatabaseProperties.PREFIX, DatabaseProperties.class);
			user = settings.getRequiredProperty(DatabaseProperties.PREFIX + ".username");
		}
		catch (RuntimeException unresolved) {
			throw new IllegalStateException("Set DB_USER_HARVEST_TEST and DB_PASSWORD_HARVEST_TEST: " + TEST_CONFIG
					+ " reads the test database login from them.");
		}
		PGSimpleDataSource dataSource = new PGSimpleDataSource();
		dataSource.setServerNames(new String[] { database.host() });
		dataSource.setPortNumbers(new int[] { database.port() });
		dataSource.setDatabaseName(database.name());
		dataSource.setUser(user);
		dataSource.setPassword(database.password().reveal());
		return dataSource;
	}

	private static int freePort() throws IOException {
		try (ServerSocket socket = new ServerSocket(0)) {
			return socket.getLocalPort();
		}
	}
}
