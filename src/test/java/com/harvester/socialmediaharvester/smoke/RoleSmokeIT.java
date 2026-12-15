package com.harvester.socialmediaharvester.smoke;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.support.ApiSession;
import com.harvester.socialmediaharvester.support.AppFromJar;
import com.harvester.socialmediaharvester.support.TestClock;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Browser smoke tests: the packaged jar plus Playwright signing in as each role; {@code ./mvnw verify -Psmoke} only.
 * A ticket adding a screen adds its rows to {@code smoke/tests/roles.js}, and here only the data its checks need.
 */
class RoleSmokeIT {

	private static final String MEMBER_PASSWORD = "smoke-test-member-password";
	private static final String TOP_PLAYS = "Xq8VlTnD2aA";

	private static final Pattern TIMESTAMP = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z");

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
		String seed = JsonMapper.builder().build().writeValueAsString(seedData());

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

	/** Waits until the scheduler has run the Handle's queued Manual Run to its end. */
	private static void awaitRunsEnded(ApiSession admin, long handleId) throws InterruptedException {
		Instant giveUp = Instant.now().plus(Duration.ofSeconds(60));
		while (Instant.now().isBefore(giveUp)) {
			JsonNode latest = admin.get("/api/handles/" + handleId + "/runs").get(0);
			String status = latest.get("status").stringValue();
			if (!"QUEUED".equals(status) && !"RUNNING".equals(status)) {
				return;
			}
			Thread.sleep(500);
		}
		throw new IllegalStateException("The seeded Manual Run did not end within 60 seconds");
	}

	/** One Brand with one collected YouTube Handle, an account for each role, and an acknowledged Alert. */
	private Map<String, Object> seedData() throws InterruptedException {
		FirstAdminProperties firstAdmin = app.firstAdmin();
		ApiSession admin = ApiSession.signIn(app.baseUrl(), firstAdmin.email(), firstAdmin.password().reveal());

		JsonNode brand = admin.create("/api/brands", Map.of("name", "NBA"));
		app.platformApi().enqueueRecorded("youtube/channels-for-handle-known.json");
		JsonNode handle = admin.create("/api/brands/" + brand.get("id").asLong() + "/handles",
				Map.of("platform", "youtube", "name", "@NBA"));
		for (String recording : List.of("channels-by-id.json", "playlist-items-page-1.json",
				"playlist-items-page-2.json", "videos.json")) {
			app.platformApi().enqueueRecorded("youtube/" + recording, RoleSmokeIT::asIfRecordedToday);
		}
		admin.post("/api/manual-runs", Map.of("handleId", handle.get("id").asLong()), 202);
		awaitRunsEnded(admin, handle.get("id").asLong());
		JsonNode post = postWithId(admin.get("/api/posts"), TOP_PLAYS);

		Map<String, Object> accounts = new LinkedHashMap<>();
		accounts.put("ADMIN", account(firstAdmin.email(), firstAdmin.password().reveal()));
		for (String role : List.of("VIEWER", "OPERATOR")) {
			String email = role.toLowerCase() + ".smoke@harvester.test";
			admin.create("/api/users", Map.of("email", email, "username", role.toLowerCase() + ".smoke",
					"temporaryPassword", MEMBER_PASSWORD, "role", role));
			accounts.put(role, account(email, MEMBER_PASSWORD));
		}

		// A second Manual Run gets no answer from the Platform API stub and Fails; the Operator acknowledges its Alert.
		admin.post("/api/manual-runs", Map.of("handleId", handle.get("id").asLong()), 202);
		awaitRunsEnded(admin, handle.get("id").asLong());
		ApiSession operator = ApiSession.signIn(app.baseUrl(), "operator.smoke@harvester.test", MEMBER_PASSWORD);
		operator.post("/api/alerts/" + awaitFailedRunAlert(admin) + "/acknowledgement",
				Map.of(), 200);

		return Map.of("baseUrl", app.baseUrl(), "accounts", accounts,
				"brand", Map.of("id", brand.get("id").asLong(), "name", brand.get("name").stringValue()),
				"handle", Map.of("id", handle.get("id").asLong(), "name", handle.get("name").stringValue()),
				"post", Map.of("id", post.get("id").asLong(), "title", post.get("title").stringValue(),
						"platformPostId", TOP_PLAYS),
				"acknowledgedBy", "operator.smoke");
	}

	/** Waits until the alert timer has raised the Failed Run's Alert, and gives its id. */
	private static long awaitFailedRunAlert(ApiSession admin) throws InterruptedException {
		Instant giveUp = Instant.now().plus(Duration.ofSeconds(60));
		while (Instant.now().isBefore(giveUp)) {
			for (JsonNode alert : admin.get("/api/alerts")) {
				if ("FAILED_RUN".equals(alert.get("kind").stringValue())) {
					return alert.get("id").asLong();
				}
			}
			Thread.sleep(500);
		}
		throw new IllegalStateException("No Failed Run Alert was raised within 60 seconds");
	}

	/**
	 * The recordings' dates are around {@link TestClock#START}, but the jar runs on the real clock: moved by the
	 * days in between, the Posts are inside the Tracking Window today as they were then.
	 */
	private static String asIfRecordedToday(String recording) {
		long days = ChronoUnit.DAYS.between(TestClock.START, Instant.now());
		return TIMESTAMP.matcher(recording)
				.replaceAll(match -> Instant.parse(match.group()).plus(days, ChronoUnit.DAYS).toString());
	}

	private static JsonNode postWithId(JsonNode posts, String platformPostId) {
		for (JsonNode post : posts) {
			if (platformPostId.equals(post.get("platformPostId").stringValue())) {
				return post;
			}
		}
		throw new IllegalStateException("The run collected no Post " + platformPostId);
	}

	private static Map<String, String> account(String email, String password) {
		return Map.of("email", email, "password", password);
	}
}
