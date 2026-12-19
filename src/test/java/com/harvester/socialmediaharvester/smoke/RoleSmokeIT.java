package com.harvester.socialmediaharvester.smoke;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.support.AppFromJar;
import com.harvester.socialmediaharvester.support.SmokeSeed;

import tools.jackson.databind.json.JsonMapper;

/**
 * Browser smoke tests: the packaged jar plus Playwright signing in as each role; {@code ./mvnw verify -Psmoke} only.
 * A ticket adding a screen adds its rows to {@code smoke/tests/roles.js}, and to {@link SmokeSeed} only what they need.
 */
class RoleSmokeIT {

	private static AppFromJar app;

	@BeforeAll
	static void startTheAppFromItsJar() throws IOException {
		Path work = Files.createDirectories(Path.of(System.getProperty("smoke.work", "target/smoke")));
		app = AppFromJar.start(Path.of(System.getProperty("smoke.jar")), work);
	}

	@AfterAll
	static void stopTheApp() {
		if (app != null) {
			app.close();
		}
	}

	@Test
	void eachRoleSeesTheRightApp() throws Exception {
		FirstAdminProperties firstAdmin = app.firstAdmin();
		String seed = JsonMapper.builder().build().writeValueAsString(SmokeSeed.seed(app.baseUrl(),
				app.platformApi(), firstAdmin.email(), firstAdmin.password().reveal()));

		Path smoke = Path.of(System.getProperty("smoke.dir", "smoke"));
		Path report = app.log().resolveSibling("playwright.log");
		// Not inheritIO: the test JVM's own standard streams are Maven's channel to it.
		ProcessBuilder playwright = new ProcessBuilder(System.getProperty("smoke.node", "node"),
				"node_modules/@playwright/test/cli.js", "test").directory(smoke.toFile())
				.redirectErrorStream(true).redirectOutput(report.toFile());
		playwright.environment().put("HARVESTER_SMOKE_SEED", seed);

		int exitCode = playwright.start().waitFor();
		System.out.println(Files.readString(report));
		assertThat(exitCode).as("Playwright exit code (output: %s, the app's: %s)", report, app.log()).isZero();
	}
}
