package com.harvester.socialmediaharvester.support;

import static com.harvester.socialmediaharvester.support.NbaRecordings.TOP_PLAYS;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

/**
 * The smoke tests' data, set up over HTTP in a running app with its scheduler and alert timer on. Blocking.
 * Shared by {@code RoleSmokeIT} and {@code start-mocked-app-for-agents --seed}, so the smoke tests keep it working.
 */
public final class SmokeSeed {

	private static final String MEMBER_PASSWORD = "smoke-test-member-password";
	private static final Pattern TIMESTAMP = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z");
	private static final Duration WAIT_LIMIT = Duration.ofSeconds(60);

	private SmokeSeed() {
	}

	/**
	 * One Brand with one collected YouTube Handle, an account for each role, and an acknowledged Alert, created as the
	 * first Admin; gives {@code smoke/tests/seed.js}'s {@code HARVESTER_SMOKE_SEED}, and the members' usernames.
	 */
	public static Map<String, Object> seed(String baseUrl, PlatformApiStub platformApi, String adminEmail,
			String adminPassword) throws InterruptedException {
		ApiSession admin = ApiSession.signIn(baseUrl, adminEmail, adminPassword);

		JsonNode brand = admin.create("/api/brands", Map.of("name", "NBA"));
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json");
		JsonNode handle = admin.create("/api/brands/" + brand.get("id").asLong() + "/handles",
				Map.of("platform", "youtube", "name", "@NBA"));
		for (String recording : List.of("channels-by-id.json", "playlist-items-page-1.json",
				"playlist-items-page-2.json", "videos.json")) {
			platformApi.enqueueRecorded("youtube/" + recording, SmokeSeed::asIfRecordedToday);
		}
		admin.post("/api/manual-runs", Map.of("handleId", handle.get("id").asLong()), 202);
		awaitRunsEnded(admin, handle.get("id").asLong());
		JsonNode post = postWithId(admin.get("/api/posts"), TOP_PLAYS);

		Map<String, Object> accounts = new LinkedHashMap<>();
		accounts.put("ADMIN", account(adminEmail, adminPassword));
		for (String role : List.of("VIEWER", "OPERATOR")) {
			String email = role.toLowerCase() + ".smoke@harvester.test";
			String username = role.toLowerCase() + ".smoke";
			admin.create("/api/users", Map.of("email", email, "username", username,
					"temporaryPassword", MEMBER_PASSWORD, "role", role));
			accounts.put(role, Map.of("email", email, "username", username, "password", MEMBER_PASSWORD));
		}

		// A second Manual Run gets no answer from the Platform API stub and Fails; the Operator acknowledges its Alert.
		admin.post("/api/manual-runs", Map.of("handleId", handle.get("id").asLong()), 202);
		awaitRunsEnded(admin, handle.get("id").asLong());
		ApiSession operator = ApiSession.signIn(baseUrl, "operator.smoke@harvester.test", MEMBER_PASSWORD);
		operator.post("/api/alerts/" + awaitFailedRunAlert(admin) + "/acknowledgement",
				Map.of(), 200);

		return Map.of("baseUrl", baseUrl, "accounts", accounts,
				"brand", Map.of("id", brand.get("id").asLong(), "name", brand.get("name").stringValue()),
				"handle", Map.of("id", handle.get("id").asLong(), "name", handle.get("name").stringValue()),
				"post", Map.of("id", post.get("id").asLong(), "title", post.get("title").stringValue(),
						"platformPostId", TOP_PLAYS),
				"acknowledgedBy", "operator.smoke");
	}

	/** Waits until the scheduler has run the Handle's queued Manual Run to its end. */
	private static void awaitRunsEnded(ApiSession admin, long handleId) throws InterruptedException {
		Instant giveUp = Instant.now().plus(WAIT_LIMIT);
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

	/** Waits until the alert timer has raised the Failed Run's Alert, and gives its id. */
	private static long awaitFailedRunAlert(ApiSession admin) throws InterruptedException {
		Instant giveUp = Instant.now().plus(WAIT_LIMIT);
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
	 * The recordings' dates are around {@link TestClock#START}, but the app runs on the real clock: moved by the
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
