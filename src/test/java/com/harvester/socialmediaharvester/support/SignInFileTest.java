package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The file {@code scripts/start-mocked-app-for-agents} writes sign-in variables to: sourced by bash, owner-only. */
class SignInFileTest {

	@TempDir
	Path folder;

	@Test
	void sourcingTheFileSetsEachVariableToItsExactValue() throws Exception {
		Map<String, String> variables = new LinkedHashMap<>();
		variables.put("HARVESTER_FIRST_ADMIN_EMAIL", "first.admin@harvester.test");
		variables.put("TRICKY", "it's $HOME `date` \"quoted\" \\ end");
		Path file = folder.resolve("sign-in.env");

		SignInFile.write(file, variables);

		assertThat(sourcedInBash(file, "$HARVESTER_FIRST_ADMIN_EMAIL|$TRICKY"))
				.isEqualTo("first.admin@harvester.test|it's $HOME `date` \"quoted\" \\ end");
	}

	@Test
	void theVariablesAreExportedToProgramsStartedAfterSourcing() throws Exception {
		Path file = folder.resolve("sign-in.env");

		SignInFile.write(file, Map.of("HARVESTER_FIRST_ADMIN_PASSWORD", "s3cret"));

		assertThat(sourcedInBash(file, "$(bash -c 'printf %s \"$HARVESTER_FIRST_ADMIN_PASSWORD\"')"))
				.isEqualTo("s3cret");
	}

	@Test
	void onlyItsOwnerCanReadIt() throws IOException {
		Path file = folder.resolve("sign-in.env");

		SignInFile.write(file, Map.of("HARVESTER_FIRST_ADMIN_PASSWORD", "s3cret"));

		assertThat(Files.getPosixFilePermissions(file))
				.isEqualTo(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
	}

	private static String sourcedInBash(Path file, String expression) throws Exception {
		Process bash = new ProcessBuilder("bash", "-c", "set -eu; source \"$1\"; printf %s \"" + expression + "\"", "_",
				file.toString()).redirectErrorStream(true).start();
		String output = new String(bash.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		assertThat(bash.waitFor()).as("bash exit code (output: %s)", output).isZero();
		return output;
	}
}
