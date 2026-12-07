package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.harvester.socialmediaharvester.support.ThrowawayPostgres.Location;
import com.harvester.socialmediaharvester.support.ThrowawayPostgres.Login;

/**
 * A test JVM's own PostgreSQL: started from a template, with harvester_test ready behind a password, and gone with
 * its folder once stopped. Each test here uses its own folder, apart from the server this JVM's other tests use.
 */
class ThrowawayPostgresTest {

	private static TestJvm goneJvm;

	@TempDir
	Path folder;

	@Test
	void aStartedServerHasTheTestDatabaseOwnedByTheLogin() throws SQLException {
		ThrowawayPostgres server = startFor(TestJvm.current());
		try (Connection connection = server.connect();
				Statement statement = connection.createStatement();
				ResultSet result = statement.executeQuery(
						"SELECT current_database(), pg_get_userbyid(datdba) = current_user"
								+ " FROM pg_database WHERE datname = current_database()")) {
			result.next();
			assertThat(result.getString(1)).isEqualTo("harvester_test");
			assertThat(result.getBoolean(2)).as("the login owns harvester_test").isTrue();
		}
		finally {
			server.stop();
		}
	}

	@Test
	void aWrongPasswordIsRefused() {
		ThrowawayPostgres server = startFor(TestJvm.current());
		try {
			assertThatThrownBy(() -> server.connect("not-the-password").close())
					.isInstanceOf(SQLException.class)
					.hasMessageContaining("password authentication failed");
		}
		finally {
			server.stop();
		}
	}

	@Test
	void aStoppedServerIsGoneWithItsFolder() {
		ThrowawayPostgres server = startFor(TestJvm.current());

		server.stop();

		assertThatThrownBy(server::connect).isInstanceOf(SQLException.class);
		assertThat(location().dataFolderOf(TestJvm.current())).doesNotExist();
	}

	@Test
	void theServerOfAJvmThatIsGoneIsStoppedAndDeletedByTheNextOne() throws Exception {
		ThrowawayPostgres leftover = startFor(goneJvm());
		try {
			startFor(TestJvm.current()).stop();

			assertThatThrownBy(leftover::connect).isInstanceOf(SQLException.class);
			assertThat(location().dataFolderOf(goneJvm())).doesNotExist();
		}
		finally {
			leftover.stop();
		}
	}

	@Test
	void theServerOfAJvmStillRunningIsLeftAlone() throws SQLException {
		ThrowawayPostgres running = startFor(TestJvm.current());
		try {
			assertThat(ThrowawayPostgres.sweepLeftovers(location())).isEmpty();
			try (Connection connection = running.connect()) {
				assertThat(connection.isValid(5)).isTrue();
			}
		}
		finally {
			running.stop();
		}
	}

	@Test
	void aProcessWithTheJvmsPidIsTheJvmOnlyIfItStartedThenOrItsStartCannotBeRead() {
		TestJvm current = TestJvm.current();
		Instant started = Instant.ofEpochMilli(current.startedAtMillis());

		assertThat(current.isRunning()).isTrue();
		assertThat(current.couldHaveStartedAt(Optional.of(started))).isTrue();
		assertThat(current.couldHaveStartedAt(Optional.of(started.plusMillis(1)))).isFalse();
		assertThat(current.couldHaveStartedAt(Optional.empty())).isTrue();
	}

	@Test
	void withoutPostgresInstalledTheMessageSaysHowToInstallIt(@TempDir Path emptyBin) {
		assertThatThrownBy(() -> ThrowawayPostgres.start(new Location(emptyBin, folder), TestJvm.current(),
				Login.fromEnvironment()))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("The PostgreSQL 17 server is not installed")
				.hasMessageContaining("Rebuild the dev container")
				.hasMessageContaining("as root")
				.hasMessageContaining("apt-get install -y postgresql-17")
				.hasMessageContaining("-Dharvester.test-postgres.bin=/usr/lib/postgresql/18/bin")
				.message().doesNotContain("sudo");
		assertThat(folder).isEmptyDirectory();
	}

	@Test
	void withoutTheLoginVariablesTheMessageNamesThem() {
		assertThatThrownBy(() -> Login.from(Map.<String, String>of()::get))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("Environment variable DB_USER_HARVEST_TEST is not set.");
		assertThatThrownBy(() -> Login.from(Map.of("DB_USER_HARVEST_TEST", "someone")::get))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("Environment variable DB_PASSWORD_HARVEST_TEST is not set.");
	}

	private ThrowawayPostgres startFor(TestJvm owner) {
		return ThrowawayPostgres.start(location(), owner, Login.fromEnvironment());
	}

	private Location location() {
		return new Location(ThrowawayPostgres.DEFAULT_BIN, folder);
	}

	/** A JVM that has exited: a process this test started and waited for. */
	private static TestJvm goneJvm() throws Exception {
		if (goneJvm == null) {
			Process process = new ProcessBuilder("sleep", "60").start();
			TestJvm jvm = TestJvm.of(process.toHandle()).orElseThrow();
			process.destroy();
			process.waitFor();
			goneJvm = jvm;
		}
		return goneJvm;
	}
}
