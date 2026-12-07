package com.harvester.socialmediaharvester.support;

import java.io.IOException;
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
import java.sql.Statement;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * This test JVM's own PostgreSQL, thrown away when the JVM exits: a copy of a template made once by
 * {@code initdb}, started on 127.0.0.1 and a free port without crash safety, holding an empty
 * {@code harvester_test}. Every test in the JVM uses it, so test JVMs and parallel builds never share a server
 * (ADR 0013). Folders of JVMs that died without stopping theirs are cleaned up by the next JVM to start one.
 * Blocking, on the JUnit thread.
 */
public final class ThrowawayPostgres {

	/** Where this JVM's server listens; application-test.yml reads them. */
	public static final String HOST_PROPERTY = "harvester.test-postgres.host";
	public static final String PORT_PROPERTY = "harvester.test-postgres.port";
	/** Overrides where the PostgreSQL 17 server binaries are, and the folder the servers live in. */
	static final String BIN_PROPERTY = "harvester.test-postgres.bin";
	static final String FOLDER_PROPERTY = "harvester.test-postgres.folder";

	static final Path DEFAULT_BIN = Path.of("/usr/lib/postgresql/17/bin");
	static final String HOST = "127.0.0.1";
	/** initdb's superuser; the server trusts every connection, so it has no password. */
	public static final String USER = "postgres";
	static final String DATABASE = "harvester_test";

	private static final Logger log = LoggerFactory.getLogger(ThrowawayPostgres.class);
	private static final String SYSTEM_USER = "postgres";
	private static final List<String> BINARIES = List.of("initdb", "pg_ctl", "postgres");
	/** Test data is thrown away, so crash safety is off; mmap keeps it out of the container's 64 MB /dev/shm. */
	private static final List<String> SERVER_SETTINGS = List.of("listen_addresses=" + HOST,
			"unix_socket_directories=''", "fsync=off", "synchronous_commit=off", "full_page_writes=off",
			"dynamic_shared_memory_type=mmap");
	private static final int PORT_ATTEMPTS = 10;
	private static final Pattern MAJOR_VERSION = Pattern.compile("\\(PostgreSQL\\) (\\d+)");
	private static final Pattern AREA_NAME = Pattern.compile(
			"(?:Africa|America|Antarctica|Arctic|Asia|Atlantic|Australia|Europe|Indian|Pacific|Etc)/.+");
	private static final Pattern LEFTOVER = Pattern.compile("(?:jvm|template-\\d+-building)-(\\d+-\\d+)");

	private static ThrowawayPostgres thisJvm;
	private static RuntimeException thisJvmFailure;

	private final Path bin;
	private final Path dataFolder;
	private final int port;

	private ThrowawayPostgres(Path bin, Path dataFolder, int port) {
		this.bin = bin;
		this.dataFolder = dataFolder;
		this.port = port;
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
				thisJvm = start(configuredBin(), configuredFolder(), TestJvm.current());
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

	/** Fails with the install commands if the PostgreSQL server binaries this JVM would use are missing. */
	static void checkInstalled() {
		checkInstalled(configuredBin());
	}

	/**
	 * Cleans up after JVMs that are gone, makes the template if there is none, and starts {@code owner}'s copy of it
	 * in {@code folder}.
	 */
	static ThrowawayPostgres start(Path bin, Path folder, TestJvm owner) {
		checkInstalled(bin);
		useAZoneNameTheServerKnows();
		Path dataFolder = folder.resolve("jvm-" + owner.name());
		try {
			prepare(folder);
			synchronized (ThrowawayPostgres.class) {
				try (FileChannel lockFile = FileChannel.open(folder.resolve(".lock"), StandardOpenOption.CREATE,
						StandardOpenOption.WRITE); FileLock lock = lockFile.lock()) {
					sweepLeftovers(bin, folder);
					Path template = template(bin, folder, owner);
					run(List.of("cp", "-a", template.toString(), dataFolder.toString()), folder);
				}
			}
			ThrowawayPostgres server = new ThrowawayPostgres(bin, dataFolder, startServer(bin, dataFolder));
			server.createTestDatabase();
			log.info("Started this test JVM's PostgreSQL on {}:{} in {}", HOST, server.port, dataFolder);
			return server;
		}
		catch (IOException failure) {
			throw new UncheckedIOException("Could not start a throwaway PostgreSQL in " + folder, failure);
		}
		catch (RuntimeException failure) {
			stop(bin, dataFolder);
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

	/** A new connection to harvester_test. */
	Connection connect() throws SQLException {
		return DriverManager.getConnection(jdbcUrl(DATABASE), USER, "");
	}

	/** Stops the server at once, without a checkpoint, and deletes its folder. */
	void stop() {
		stop(bin, dataFolder);
	}

	/**
	 * Stops the servers and deletes the folders in {@code folder} whose JVM no longer runs (crash, Ctrl+C,
	 * {@code kill -9}). Returns the folders deleted.
	 */
	static List<Path> sweepLeftovers(Path bin, Path folder) {
		List<Path> deleted = new ArrayList<>();
		try (Stream<Path> children = Files.list(folder)) {
			for (Path child : children.toList()) {
				Optional<TestJvm> owner = ownerOf(child);
				if (owner.isPresent() && !owner.get().isRunning()) {
					stop(bin, child);
					deleted.add(child);
					log.info("Deleted the throwaway PostgreSQL of {}, which is gone: {}", owner.get(), child);
				}
			}
		}
		catch (IOException failure) {
			log.warn("Could not look for leftover throwaway PostgreSQL folders in {}", folder, failure);
		}
		return deleted;
	}

	private static Optional<TestJvm> ownerOf(Path child) {
		Matcher matcher = LEFTOVER.matcher(child.getFileName().toString());
		return matcher.matches() ? TestJvm.parse(matcher.group(1)) : Optional.empty();
	}

	private static void stop(Path bin, Path dataFolder) {
		if (Files.exists(dataFolder.resolve("postmaster.pid"))) {
			try {
				runAsPostgres(List.of(bin.resolve("pg_ctl").toString(), "stop", "-m", "immediate", "-D",
						dataFolder.toString()), dataFolder.getParent());
			}
			catch (RuntimeException failure) {
				log.warn("Could not stop the throwaway PostgreSQL in {}", dataFolder, failure);
			}
		}
		deleteRecursively(dataFolder);
	}

	/** The JDBC and R2DBC drivers send the JVM's zone name, which the server refuses if it does not know it. */
	private static void useAZoneNameTheServerKnows() {
		ZoneId jvmZone = ZoneId.systemDefault();
		ZoneId serverZone = zoneTheServerKnows(jvmZone);
		if (!serverZone.equals(jvmZone)) {
			log.info("Using time zone {} for {}, whose name PostgreSQL may not know", serverZone, jvmZone);
			TimeZone.setDefault(TimeZone.getTimeZone(serverZone));
		}
	}

	/**
	 * The zone under its current tz database name: a legacy name such as {@code US/Eastern} becomes the zone with
	 * the same rules under an area name ({@code America/New_York}). Ubuntu's PostgreSQL uses the system's tz
	 * database, which has legacy names only with the {@code tzdata-legacy} package.
	 */
	static ZoneId zoneTheServerKnows(ZoneId zone) {
		if (!zone.getId().contains("/") || hasAreaName(zone.getId())) {
			return zone;
		}
		return ZoneId.getAvailableZoneIds().stream()
				.filter(ThrowawayPostgres::hasAreaName)
				.sorted()
				.map(ZoneId::of)
				.filter(candidate -> candidate.getRules().equals(zone.getRules()))
				.findFirst()
				.orElse(zone);
	}

	private static boolean hasAreaName(String zoneId) {
		return AREA_NAME.matcher(zoneId).matches();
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
				user). The tests start their own throwaway PostgreSQL. Rebuild the dev container, or install it:
				  sudo apt-get update && sudo apt-get install -y postgresql-common
				  sudo /usr/share/postgresql-common/pgdg/apt.postgresql.org.sh -y
				  echo 'create_main_cluster = false' | sudo tee /etc/postgresql-common/createcluster.d/no-main.conf
				  sudo apt-get install -y postgresql-17""".formatted(bin);
	}

	/** Made once, under the lock, and renamed into place in one step, so a crash never leaves half a template. */
	private static Path template(Path bin, Path folder, TestJvm owner) throws IOException {
		String name = "template-" + majorVersion(bin);
		Path template = folder.resolve(name);
		if (!Files.isDirectory(template)) {
			Path building = folder.resolve(name + "-building-" + owner.name());
			deleteRecursively(building);
			runAsPostgres(List.of(bin.resolve("initdb").toString(), "--no-sync", "--auth=trust", "-U", USER,
					"-E", "UTF8", "--locale=C", "-D", building.toString()), folder);
			Files.move(building, template, StandardCopyOption.ATOMIC_MOVE);
			log.info("Made the throwaway PostgreSQL template {}", template);
		}
		return template;
	}

	private static String majorVersion(Path bin) {
		String version = run(List.of(bin.resolve("postgres").toString(), "--version"), bin);
		Matcher matcher = MAJOR_VERSION.matcher(version);
		if (!matcher.find()) {
			throw new IllegalStateException("Could not read the PostgreSQL version from: " + version);
		}
		return matcher.group(1);
	}

	/** Starts on a free port, trying another if a JVM starting beside this one takes it first. */
	private static int startServer(Path bin, Path dataFolder) throws IOException {
		Path serverLog = dataFolder.resolve("server.log");
		String lastLog = "";
		for (int attempt = 1; attempt <= PORT_ATTEMPTS; attempt++) {
			int port = freePort();
			List<String> options = new ArrayList<>(List.of("-p", String.valueOf(port)));
			SERVER_SETTINGS.forEach(setting -> options.addAll(List.of("-c", setting)));
			try {
				runAsPostgres(List.of(bin.resolve("pg_ctl").toString(), "start", "-w", "-t", "60", "-D",
						dataFolder.toString(), "-l", serverLog.toString(), "-o", String.join(" ", options)),
						dataFolder);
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

	private void createTestDatabase() {
		try (Connection connection = DriverManager.getConnection(jdbcUrl("postgres"), USER, "");
				Statement statement = connection.createStatement()) {
			statement.execute("CREATE DATABASE " + DATABASE);
		}
		catch (SQLException failure) {
			throw new IllegalStateException("Could not create " + DATABASE + " on the throwaway PostgreSQL",
					failure);
		}
	}

	private static int freePort() throws IOException {
		try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName(HOST))) {
			return socket.getLocalPort();
		}
	}

	/** PostgreSQL refuses to run as root, so as root the folder goes to the postgres user and so do the commands. */
	private static void prepare(Path folder) throws IOException {
		Files.createDirectories(folder);
		if (isRoot()) {
			Files.setOwner(folder, systemUser().orElseThrow());
		}
	}

	private static String runAsPostgres(List<String> command, Path workingFolder) {
		List<String> asPostgres = new ArrayList<>();
		if (isRoot()) {
			asPostgres.addAll(List.of("runuser", "-u", SYSTEM_USER, "--"));
		}
		asPostgres.addAll(command);
		return run(asPostgres, workingFolder);
	}

	private static String run(List<String> command, Path workingFolder) {
		try {
			Process process = new ProcessBuilder(command).directory(workingFolder.toFile())
					.redirectErrorStream(true).start();
			String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			if (process.waitFor() != 0) {
				throw new IllegalStateException(String.join(" ", command) + " failed:\n" + output);
			}
			return output;
		}
		catch (IOException failure) {
			throw new UncheckedIOException("Could not run " + command.getFirst(), failure);
		}
		catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted running " + command.getFirst(), interrupted);
		}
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

	private static Path configuredBin() {
		String bin = System.getProperty(BIN_PROPERTY);
		return bin == null || bin.isBlank() ? DEFAULT_BIN : Path.of(bin);
	}

	private static Path configuredFolder() {
		String folder = System.getProperty(FOLDER_PROPERTY);
		return folder == null || folder.isBlank()
				? Path.of(System.getProperty("java.io.tmpdir"), "harvester-test-postgres")
				: Path.of(folder);
	}
}
