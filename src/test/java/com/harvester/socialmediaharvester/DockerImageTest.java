package com.harvester.socialmediaharvester;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The Dockerfile and .dockerignore, read as text. The dev container has no Docker, so the image itself is
 * built and run wherever Docker is available; these checks guard what can be seen without building it.
 */
class DockerImageTest {

	private static final Pattern SECRET_NAME = Pattern.compile(
			"DB_USER|DB_PASSWORD|PLATFORM_SEC_|HARVESTER_FIRST_ADMIN|PASSWORD|SECRET|TOKEN", Pattern.CASE_INSENSITIVE);

	@Test
	void buildsInOneStageAndRunsInAnotherFromTheBuiltJar() throws IOException {
		List<String> instructions = instructions();

		assertThat(instructions).filteredOn(line -> line.startsWith("FROM ")).hasSizeGreaterThanOrEqualTo(2);
		assertThat(instructions).anyMatch(line -> line.matches("COPY --from=build .*\\.jar.*"));
	}

	@Test
	void theBuildStageBuildsTheReactAppIntoTheJar() throws IOException {
		// The Maven build runs the frontend build (frontend-maven-plugin), so -Dskip.npm would ship no React app.
		assertThat(instructions()).anyMatch(line -> line.startsWith("COPY frontend/"))
				.noneMatch(line -> line.contains("skip.npm"));
	}

	@Test
	void actuatorHealthIsTheContainerHealthCheck() throws IOException {
		assertThat(instructions()).filteredOn(line -> line.startsWith("HEALTHCHECK "))
				.singleElement().asString().contains("/actuator/health");
	}

	@Test
	void noSecretIsWrittenIntoTheImage() throws IOException {
		assertThat(instructions()).filteredOn(line -> line.startsWith("ENV ") || line.startsWith("ARG "))
				.noneMatch(line -> SECRET_NAME.matcher(line).find());
	}

	@Test
	void envFilesAndLocalBuildOutputStayOutOfTheBuildContext() throws IOException {
		assertThat(Files.readAllLines(Path.of(".dockerignore")))
				.contains(".env", "**/.env*", "target/", "frontend/node_modules/", "frontend/node/");
	}

	/** Dockerfile instructions with comments dropped and backslash continuations joined. */
	private static List<String> instructions() throws IOException {
		String joined = Files.readAllLines(Path.of("Dockerfile")).stream()
				.map(String::strip)
				.filter(line -> !line.startsWith("#"))
				.reduce("", (text, line) -> text.endsWith("\\") ? text.substring(0, text.length() - 1) + " " + line
						: text + "\n" + line);
		return joined.lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
	}
}
