package com.harvester.socialmediaharvester.support;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.UserPrincipal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * This test JVM's own PostgreSQL, holding an empty {@code harvester_test} and thrown away when the JVM exits (ADR
 * 0013). Blocking, on the JUnit thread.
 */
public final class ThrowawayPostgres {

	/** Where this JVM's server listens; application-test.yml reads them. */
	public static final String HOST_PROPERTY = "harvester.test-postgres.host";
	public static final String PORT_PROPERTY = "harvester.test-postgres.port";
	/** Set by Surefire and Failsafe in the JVMs that run tests, so only those start a server. */
	static final String START_PROPERTY = "harvester.test-postgres.start";
	/** Overrides where the PostgreSQL 17 server binaries are, and the folder the servers live in. */
	static final String BIN_PROPERTY = "harvester.test-postgres.bin";
	static final String FOLDER_PROPERTY = "harvester.test-postgres.folder";

	static final Path DEFAULT_BIN = Path.of("/usr/lib/postgresql/17/bin");
	static final String HOST = "127.0.0.1";
	static final String DATABASE = "harvester_test";

	private static final Logger log = LoggerFactory.getLogger(ThrowawayPostgres.class);
	/** The system user the server runs as, and initdb's superuser, which has no password and so cannot sign in. */
	private static final String SYSTEM_USER = "postgres";
	private static final List<String> BINARIES = List.of("initdb", "pg_ctl", "postgres");
	/** Test data is thrown away, so crash safety is off; mmap keeps it out of the container's 64 MB /dev/shm. */
	private static final List<String> SERVER_SETTINGS = List.of("listen_addresses=" + HOST,
			"unix_socket_directories=''", "fsync=off", "synchronous_commit=off", "full_page_writes=off",
			"dynamic_shared_memory_type=mmap");
	/** Bump when the initdb options change, so a template made with the old ones is never reused. */
	private static final String TEMPLATE_FORMAT = "2";
	private static final String JVM_FOLDER_PREFIX = "jvm-";
	private static final int PORT_ATTEMPTS = 10;
	private static final Duration QUICK_COMMAND_LIMIT = Duration.ofSeconds(30);
	private static final Duration SLOW_COMMAND_LIMIT = Duration.ofMinutes(2);
	private static final int START_WAIT_SECONDS = 60;
	private static final Pattern MAJOR_VERSION = Pattern.compile("\\(PostgreSQL\\) (\\d+)");
	private static final Pattern LEFTOVER = Pattern.compile(
			"(?:" + JVM_FOLDER_PREFIX + "|template-\\d+-\\d+-building-)(\\d+-\\d+)");
	private static final Pattern SINGLE_USER_FAILURE = Pattern.compile("\\b(?:ERROR|FATAL|PANIC):");

	private static ThrowawayPostgres thisJvm;
	private static RuntimeException thisJvmFailure;

	private final Location location;
	private final Path dataFolder;
	private final Login login;
	private final int port;

	private ThrowawayPostgres(Location location, Path dataFolder, Login login, int port) {
		this.location = location;
		this.dataFolder = dataFolder;
		this.login = login;
		this.port = port;
	}

	/** The server binaries, and the folder holding the template and every test JVM's server. */
	record Location(Path bin, Path folder) {

		static Location configured() {
			String bin = System.getProperty(BIN_PROPERTY);
			String folder = System.getProperty(FOLDER_PROPERTY);
			return new Location(bin == null || bin.isBlank() ? DEFAULT_BIN : Path.of(bin),
					folder == null || folder.isBlank()
							? Path.of(System.getProperty("java.io.tmpdir"), "harvester-test-postgres")
							: Path.of(folder));
		}

		/** The folder {@code jvm}'s server lives in. */
		Path dataFolderOf(TestJvm jvm) {
			return folder.resolve(JVM_FOLDER_PREFIX + jvm.name());
		}

		Path binary(String name) {
			return bin.resolve(name);
		}
	}

	/** The test profile's login (application-test.yml), which the server is made with and checks the password of. */
	record Login(String user, String password) {

		static final String USER_VARIABLE = "DB_USER_HARVEST_TEST";
		static final String PASSWORD_VARIABLE = "DB_PASSWORD_HARVEST_TEST";

		static Login fromEnvironment() {
			return from(System::getenv);
		}

		static Login from(UnaryOperator<String> environment) {
			return new Login(required(environment, USER_VARIABLE), required(environment, PASSWORD_VARIABLE));
		}

		private static String required(UnaryOperator<String> environment, String variable) {
			String value = environment.apply(variable);
			if (value == null || value.isBlank()) {
				throw new IllegalStateException("Environment variable " + variable + " is not set. "
						+ "application-test.yml reads the database login from it, and the tests' throwaway "
						+ "PostgreSQL is made with it; set it before running the tests.");
			}
			return value;
		}

		@Override
		public String toString() {
			return "Login[from " + USER_VARIABLE + " and " + PASSWORD_VARIABLE + "]";
		}
	}

	/**
	 * This JVM's server, started on the first call and stopped by a shutdown hook. If it cannot start, every call
	 * fails with the same message, so every test fails at once with it.
	 */
	public static synchronized ThrowawayPostgres thisJvm() {
		if (thisJvmFailure != null) {
			throw thisJvmFailure;
		}
		if (thisJvm == null) {
			try {
				thisJvm = start(Location.configured(), TestJvm.current(), Login.fromEnvironment());
			}
			catch (RuntimeException failure) {
				thisJvmFailure = failure;
				throw failure;
			}
			Runtime.getRuntime().addShutdownHook(new Thread(thisJvm::stop, "stop-throwaway-postgres"));
			System.setProperty(HOST_PROPERTY, HOST);
			System.setProperty(PORT_PROPERTY, String.valueOf(thisJvm.port));
		}
		return thisJvm;
	}

	/** Whether this JVM runs tests and so starts a server; see {@link #START_PROPERTY}. */
	static boolean startsAServer() {
		return Boolean.getBoolean(START_PROPERTY);
	}

	/** Fails with the install commands if the PostgreSQL server binaries this JVM would use are missing. */
	static void checkInstalled() {
		checkInstalled(Location.configured().bin());
	}

	/**
	 * Cleans up after JVMs that are gone, makes the template if there is none, and starts {@code owner}'s copy of it
	 * with {@code login}. If anything fails, the copy is stopped and deleted.
	 */
	static ThrowawayPostgres start(Location location, TestJvm owner, Login login) {
		checkInstalled(location.bin());
		Path dataFolder = location.dataFolderOf(owner);
		try {
			createFolderOwnedByPostgres(location.folder());
			copyTemplate(location, owner, dataFolder);
			addLoginAndDatabase(location, dataFolder, login);
			ThrowawayPostgres server = new ThrowawayPostgres(location, dataFolder, login,
					startServer(location, dataFolder));
			log.info("Started this test JVM's PostgreSQL on {}:{} in {}", HOST, server.port, dataFolder);
			return server;
		}
		catch (IOException failure) {
			stop(location, dataFolder);
			throw new UncheckedIOException("Could not start a throwaway PostgreSQL in " + location.folder(), failure);
		}
		catch (RuntimeException failure) {
			stop(location, dataFolder);
			throw failure;
		}
	}

	public String host() {
		return HOST;
	}

	public int port() {
		return port;
	}

	/** A JDBC URL of a database on this server. */
	public String jdbcUrl(String database) {
		return "jdbc:postgresql://" + HOST + ":" + port + "/" + database;
	}

	/** A new connection to harvester_test, signed in with the server's login. */
	Connection connect() throws SQLException {
		return connect(login.password());
	}

	/** A new connection to harvester_test as the server's login user, with {@code password}. */
	Connection connect(String password) throws SQLException {
		return DriverManager.getConnection(jdbcUrl(DATABASE), login.user(), password);
	}

	/** Stops the server at once, without a checkpoint, and deletes its folder. */
	void stop() {
		stop(location, dataFolder);
	}

	/**
	 * Stops the servers and deletes the folders in the location's folder whose JVM no longer runs (crash, Ctrl+C,
	 * {@code kill -9}). Returns the folders deleted.
	 */
	static List<Path> sweepLeftovers(Location location) {
		List<Path> deleted = new ArrayList<>();
		try (Stream<Path> children = Files.list(location.folder())) {
			for (Path child : children.toList()) {
				Optional<TestJvm> owner = ownerOf(child);
				if (owner.isPresent() && !owner.get().isRunning()) {
					stop(location, child);
					deleted.add(child);
					log.info("Deleted the throwaway PostgreSQL of {}, which is gone: {}", owner.get(), child);
				}
			}
		}
		catch (IOException failure) {
			log.warn("Could not look for leftover throwaway PostgreSQL folders in {}", location.folder(), failure);
		}
		return deleted;
	}

	private static Optional<TestJvm> ownerOf(Path child) {
		Matcher matcher = LEFTOVER.matcher(child.getFileName().toString());
		return matcher.matches() ? TestJvm.parse(matcher.group(1)) : Optional.empty();
	}

	private static void stop(Location location, Path dataFolder) {
		if (Files.exists(dataFolder.resolve("postmaster.pid"))) {
			try {
				runAsPostgres(List.of(location.binary("pg_ctl").toString(), "stop", "-m", "immediate", "-D",
						dataFolder.toString()), dataFolder.getParent(), QUICK_COMMAND_LIMIT);
			}
			catch (RuntimeException failure) {
				log.warn("Could not stop the throwaway PostgreSQL in {}", dataFolder, failure);
			}
		}
		deleteRecursively(dataFolder);
	}

	private static void checkInstalled(Path bin) {
		boolean installed = BINARIES.stream().allMatch(binary -> Files.isExecutable(bin.resolve(binary)))
				&& (!isRoot() || systemUser().isPresent());
		if (!installed) {
			throw new IllegalStateException(installMessage(bin));
		}
	}

	static String installMessage(Path bin) {
		return """
				The PostgreSQL 17 server is not installed (no initdb, pg_ctl and postgres in %s, or no postgres \
				user). The tests start their own throwaway PostgreSQL. Rebuild the dev container, or install it as \
				root:
				  apt-get update && apt-get install -y postgresql-common
				  /usr/share/postgresql-common/pgdg/apt.postgresql.org.sh -y
				  echo 'create_main_cluster = false' > /etc/postgresql-common/createcluster.d/no-main.conf
				  apt-get install -y postgresql-17
				If PostgreSQL 18 is installed instead, run the tests with \
				-D%s=/usr/lib/postgresql/18/bin""".formatted(bin, BIN_PROPERTY);
	}

	/** Under a file lock, so JVMs starting side by side neither race on the template nor sweep each other. */
	private static void copyTemplate(Location location, TestJvm owner, Path dataFolder) throws IOException {
		synchronized (ThrowawayPostgres.class) {
			try (FileChannel lockFile = FileChannel.open(location.folder().resolve(".lock"),
					StandardOpenOption.CREATE, StandardOpenOption.WRITE); FileLock lock = lockFile.lock()) {
				sweepLeftovers(location);
				Path template = template(location, owner);
				run(List.of("cp", "-a", template.toString(), dataFolder.toString()), location.folder(),
						SLOW_COMMAND_LIMIT);
			}
		}
	}

	/**
	 * Made once and renamed into place in one step, so a crash never leaves half a template. Only the login made
	 * per JVM ({@link #addLoginAndDatabase}) can sign in, with a password, and only over TCP.
	 */
	private static Path template(Location location, TestJvm owner) throws IOException {
		String name = "template-" + majorVersion(location) + "-" + TEMPLATE_FORMAT;
		Path template = location.folder().resolve(name);
		if (!Files.isDirectory(template)) {
			Path building = location.folder().resolve(name + "-building-" + owner.name());
			deleteRecursively(building);
			runAsPostgres(List.of(location.binary("initdb").toString(), "--no-sync", "--auth-local=peer",
					"--auth-host=scram-sha-256", "-U", SYSTEM_USER, "-E", "UTF8", "--locale=C.UTF-8", "-D",
					building.toString()), location.folder(), SLOW_COMMAND_LIMIT);
			Files.move(building, template, StandardCopyOption.ATOMIC_MOVE);
			log.info("Made the throwaway PostgreSQL template {}", template);
		}
		return template;
	}

	private static String majorVersion(Location location) {
		String version = run(List.of(location.binary("postgres").toString(), "--version"), location.bin(),
				QUICK_COMMAND_LIMIT);
		Matcher matcher = MAJOR_VERSION.matcher(version);
		if (!matcher.find()) {
			throw new IllegalStateException("Could not read the PostgreSQL version from: " + version);
		}
		return matcher.group(1);
	}

	/**
	 * Adds the login and harvester_test, owned by it, in single-user mode before the server listens: no connection
	 * is trusted even for a moment, and the password goes in on standard input, never on a command line.
	 */
	private static void addLoginAndDatabase(Location location, Path dataFolder, Login login) {
		String user = quotedIdentifier(login.user());
		String password = quotedLiteral(login.password());
		String addLogin = SYSTEM_USER.equals(login.user())
				? "ALTER ROLE " + user + " PASSWORD " + password
				: "CREATE ROLE " + user + " LOGIN PASSWORD " + password;
		String statements = addLogin + ";\n\nCREATE DATABASE " + DATABASE + " OWNER " + user + ";\n\n";
		// A failed statement is never written to the output, which would show the password.
		String output = runAsPostgres(List.of(location.binary("postgres").toString(), "--single", "-j", "-D",
				dataFolder.toString(), "-c", "log_min_error_statement=panic", "-c", "fsync=off", "postgres"),
				dataFolder, QUICK_COMMAND_LIMIT, statements);
		if (SINGLE_USER_FAILURE.matcher(output).find()) {
			throw new IllegalStateException("Could not add the login and " + DATABASE
					+ " to the throwaway PostgreSQL:\n" + output);
		}
	}

	private static String quotedIdentifier(String name) {
		return "\"" + name.replace("\"", "\"\"") + "\"";
	}

	private static String quotedLiteral(String text) {
		return "'" + text.replace("'", "''") + "'";
	}

	/** Starts on a free port, trying another if a JVM starting beside this one takes it first. */
	private static int startServer(Location location, Path dataFolder) throws IOException {
		Path serverLog = dataFolder.resolve("server.log");
		String lastLog = "";
		for (int attempt = 1; attempt <= PORT_ATTEMPTS; attempt++) {
			int port = freePort();
			List<String> options = new ArrayList<>(List.of("-p", String.valueOf(port)));
			SERVER_SETTINGS.forEach(setting -> options.addAll(List.of("-c", setting)));
			try {
				runAsPostgres(List.of(location.binary("pg_ctl").toString(), "start", "-w", "-t",
						String.valueOf(START_WAIT_SECONDS), "-D", dataFolder.toString(), "-l", serverLog.toString(),
						"-o", String.join(" ", options)), dataFolder,
						Duration.ofSeconds(START_WAIT_SECONDS).plus(QUICK_COMMAND_LIMIT));
				return port;
			}
			catch (IllegalStateException failed) {
				lastLog = Files.exists(serverLog) ? Files.readString(serverLog) : failed.getMessage();
				if (!lastLog.contains("Address already in use")) {
					throw new IllegalStateException("The throwaway PostgreSQL did not start:\n" + lastLog, failed);
				}
				Files.deleteIfExists(serverLog);
			}
		}
		throw new IllegalStateException("The throwaway PostgreSQL found no free port in " + PORT_ATTEMPTS
				+ " attempts:\n" + lastLog);
	}

	private static int freePort() throws IOException {
		try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName(HOST))) {
			return socket.getLocalPort();
		}
	}

	/** PostgreSQL refuses to run as root, so as root the folder goes to the postgres user and so do the commands. */
	private static void createFolderOwnedByPostgres(Path folder) throws IOException {
		Files.createDirectories(folder);
		if (isRoot()) {
			Files.setOwner(folder, systemUser().orElseThrow());
		}
	}

	private static String runAsPostgres(List<String> command, Path workingFolder, Duration limit) {
		return runAsPostgres(command, workingFolder, limit, "");
	}

	private static String runAsPostgres(List<String> command, Path workingFolder, Duration limit, String input) {
		List<String> asPostgres = new ArrayList<>();
		if (isRoot()) {
			asPostgres.addAll(List.of("runuser", "-u", SYSTEM_USER, "--"));
		}
		asPostgres.addAll(command);
		return run(asPostgres, workingFolder, limit, input);
	}

	private static String run(List<String> command, Path workingFolder, Duration limit) {
		return run(command, workingFolder, limit, "");
	}

	/** Runs {@code command} with {@code input} on standard input, and kills it if it outlasts {@code limit}. */
	private static String run(List<String> command, Path workingFolder, Duration limit, String input) {
		String commandLine = String.join(" ", command);
		Process process;
		try {
			process = new ProcessBuilder(command).directory(workingFolder.toFile()).redirectErrorStream(true).start();
		}
		catch (IOException failure) {
			throw new UncheckedIOException("Could not run " + command.getFirst(), failure);
		}
		CompletableFuture<String> output = CompletableFuture.supplyAsync(() -> readAll(process.getInputStream()));
		try {
			try (OutputStream standardInput = process.getOutputStream()) {
				standardInput.write(input.getBytes(StandardCharsets.UTF_8));
			}
			if (!process.waitFor(limit.toMillis(), TimeUnit.MILLISECONDS)) {
				kill(process);
				throw new IllegalStateException(commandLine + " did not finish within " + limit.toSeconds()
						+ " seconds, so it was stopped.");
			}
			String text = output.get(QUICK_COMMAND_LIMIT.toMillis(), TimeUnit.MILLISECONDS);
			if (process.exitValue() != 0) {
				throw new IllegalStateException(commandLine + " failed:\n" + text);
			}
			return text;
		}
		catch (IOException | ExecutionException | TimeoutException failure) {
			kill(process);
			throw new IllegalStateException("Could not run " + commandLine, failure);
		}
		catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			kill(process);
			throw new IllegalStateException("Interrupted running " + commandLine, interrupted);
		}
	}

	private static String readAll(InputStream stream) {
		try {
			return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}
		catch (IOException failure) {
			throw new UncheckedIOException(failure);
		}
	}

	private static void kill(Process process) {
		process.descendants().forEach(ProcessHandle::destroyForcibly);
		process.destroyForcibly();
	}

	private static boolean isRoot() {
		return "root".equals(System.getProperty("user.name"));
	}

	private static Optional<UserPrincipal> systemUser() {
		try {
			return Optional.of(Path.of("/").getFileSystem().getUserPrincipalLookupService()
					.lookupPrincipalByName(SYSTEM_USER));
		}
		catch (IOException noSuchUser) {
			return Optional.empty();
		}
	}

	private static void deleteRecursively(Path path) {
		if (!Files.exists(path)) {
			return;
		}
		try (Stream<Path> paths = Files.walk(path)) {
			for (Path each : paths.sorted(Comparator.reverseOrder()).toList()) {
				Files.deleteIfExists(each);
			}
		}
		catch (IOException failure) {
			log.warn("Could not delete {}", path, failure);
		}
	}
}
