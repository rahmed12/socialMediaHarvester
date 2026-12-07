package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A test JVM's own PostgreSQL: started from a template, with harvester_test ready, and gone with its folder once
 * stopped. Each test here uses its own folder, apart from the server this JVM's other tests use.
 */
class ThrowawayPostgresTest {

	private static TestJvm goneJvm;

	@TempDir
	Path folder;

	@Test
	void aStartedServerHasTheTestDatabase() throws SQLException {
		ThrowawayPostgres server = ThrowawayPostgres.start(ThrowawayPostgres.DEFAULT_BIN, folder, TestJvm.current());
		try (Connection connection = server.connect();
				Statement statement = connection.createStatement();
				ResultSet result = statement.executeQuery("SELECT current_database()")) {
			result.next();
			assertThat(result.getString(1)).isEqualTo("harvester_test");
		}
		finally {
			server.stop();
		}
	}

	@Test
	void aStoppedServerIsGoneWithItsFolder() {
		ThrowawayPostgres server = ThrowawayPostgres.start(ThrowawayPostgres.DEFAULT_BIN, folder, TestJvm.current());

		server.stop();

		assertThatThrownBy(server::connect).isInstanceOf(SQLException.class);
		assertThat(folder.resolve("jvm-" + TestJvm.current().name())).doesNotExist();
	}

	@Test
	void theServerOfAJvmThatIsGoneIsStoppedAndDeletedByTheNextOne() throws Exception {
		ThrowawayPostgres leftover = ThrowawayPostgres.start(ThrowawayPostgres.DEFAULT_BIN, folder, goneJvm());

		ThrowawayPostgres next = ThrowawayPostgres.start(ThrowawayPostgres.DEFAULT_BIN, folder, TestJvm.current());
		next.stop();

		assertThatThrownBy(leftover::connect).isInstanceOf(SQLException.class);
		assertThat(folder.resolve("jvm-" + goneJvm().name())).doesNotExist();
	}

	@Test
	void theServerOfAJvmStillRunningIsLeftAlone() throws SQLException {
		ThrowawayPostgres running = ThrowawayPostgres.start(ThrowawayPostgres.DEFAULT_BIN, folder, TestJvm.current());
		try {
			assertThat(ThrowawayPostgres.sweepLeftovers(ThrowawayPostgres.DEFAULT_BIN, folder)).isEmpty();
			try (Connection connection = running.connect()) {
				assertThat(connection.isValid(5)).isTrue();
			}
		}
		finally {
			running.stop();
		}
	}

	@Test
	void withoutPostgresInstalledTheMessageSaysHowToInstallIt(@TempDir Path emptyBin) {
		assertThatThrownBy(() -> ThrowawayPostgres.start(emptyBin, folder, TestJvm.current()))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("The PostgreSQL 17 server is not installed")
				.hasMessageContaining("Rebuild the dev container")
				.hasMessageContaining("sudo apt-get install -y postgresql-17");
		assertThat(folder).isEmptyDirectory();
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

	// Ubuntu's PostgreSQL knows legacy names like US/Eastern only with tzdata-legacy, and the JDBC driver sends the
	// JVM's zone name when it connects.
	@ParameterizedTest
	@CsvSource({
			"US/Eastern,       America/New_York",
			"Canada/Pacific,   America/Vancouver",
			"America/New_York, America/New_York",
			"Europe/Paris,     Europe/Paris",
			"UTC,              UTC" })
	void theJvmsZoneIsNamedAsTheServerKnowsIt(String jvmZone, String serverZone) {
		assertThat(ThrowawayPostgres.zoneTheServerKnows(ZoneId.of(jvmZone))).isEqualTo(ZoneId.of(serverZone));
	}
}
