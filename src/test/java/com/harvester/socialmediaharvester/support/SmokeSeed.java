package com.harvester.socialmediaharvester.support;

import static com.harvester.socialmediaharvester.support.NbaRecordings.TOP_PLAYS;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.model.Role;

import tools.jackson.databind.JsonNode;

/**
 * The smoke tests' data, set up over HTTP in an app with its scheduler and alert timer on; as JSON, seed.js reads it.
 * Shared with {@code start-mocked-app-for-agents --seed}, so the smoke tests keep it working.
 *
 * @param accounts the first Admin's, then the Viewer's and the Operator's
 * @param acknowledgedBy the username of the Operator, who acknowledged the Failed Run's Alert
 */
public record SmokeSeed(String baseUrl, Map<Role, Account> accounts, Named brand, Named handle, CollectedPost post,
		String acknowledgedBy) {

	private static final String MEMBER_PASSWORD = "smoke-test-member-password";
	private static final String MEMBER_USERNAME_SUFFIX = ".smoke";
	private static final String MEMBER_EMAIL_DOMAIN = "@harvester.test";
	private static final List<Role> MEMBER_ROLES = List.of(Role.VIEWER, Role.OPERATOR);
	private static final Pattern TIMESTAMP = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z");
	private static final Duration WAIT_LIMIT = Duration.ofSeconds(60);
	private static final Duration POLL_INTERVAL = Duration.ofMillis(500);

	/** An account to sign in with. */
	public record Account(String email, String username, String password) {

		/** The first Admin the app creates at startup. */
		static Account of(FirstAdminProperties firstAdmin) {
			return new Account(firstAdmin.email(), firstAdmin.username(), firstAdmin.password().reveal());
		}
	}

	/** A Brand or Handle. */
	public record Named(long id, String name) {
	}

	/** The Post the Manual Run collected. */
	public record CollectedPost(long id, String title, String platformPostId) {
	}

	/**
	 * One Brand with one collected YouTube Handle, an account for each role, and an acknowledged Alert, created as the
	 * first Admin. Blocking.
	 */
	public static SmokeSeed seed(AppFromJar app) throws InterruptedException {
		PlatformApiStub platformApi = app.platformApi();
		Map<Role, Account> accounts = new LinkedHashMap<>();
		accounts.put(Role.ADMIN, Account.of(app.firstAdmin()));
		ApiSession admin = signIn(app, accounts.get(Role.ADMIN));

		JsonNode brand = admin.create("/api/brands", Map.of("name", "NBA"));
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json");
		JsonNode handle = admin.create("/api/brands/" + brand.get("id").asLong() + "/handles",
				Map.of("platform", "youtube", "name", "@NBA"));
		long handleId = handle.get("id").asLong();
		for (String recording : List.of("channels-by-id.json", "playlist-items-page-1.json",
				"playlist-items-page-2.json", "videos.json")) {
			platformApi.enqueueRecorded("youtube/" + recording, SmokeSeed::asIfRecordedToday);
		}
		admin.post("/api/manual-runs", Map.of("handleId", handleId), 202);
		awaitWithin("the seeded Manual Run to end", () -> latestRunEnded(admin, handleId));
		JsonNode post = postWithId(admin.get("/api/posts"), TOP_PLAYS);

		for (Role role : MEMBER_ROLES) {
			String username = role.name().toLowerCase(Locale.ROOT) + MEMBER_USERNAME_SUFFIX;
			Account account = new Account(username + MEMBER_EMAIL_DOMAIN, username, MEMBER_PASSWORD);
			admin.create("/api/users", Map.of("email", account.email(), "username", account.username(),
					"temporaryPassword", account.password(), "role", role.name()));
			accounts.put(role, account);
		}

		// A second Manual Run gets no answer from the Platform API stub and Fails; the Operator acknowledges its Alert.
		admin.post("/api/manual-runs", Map.of("handleId", handleId), 202);
		awaitWithin("the second Manual Run to end", () -> latestRunEnded(admin, handleId));
		long alertId = awaitWithin("the Failed Run's Alert", () -> failedRunAlert(admin));
		Account operator = accounts.get(Role.OPERATOR);
		signIn(app, operator).post("/api/alerts/" + alertId + "/acknowledgement", Map.of(), 200);

		return new SmokeSeed(app.baseUrl(), Collections.unmodifiableMap(accounts),
				new Named(brand.get("id").asLong(), brand.get("name").stringValue()),
				new Named(handleId, handle.get("name").stringValue()),
				new CollectedPost(post.get("id").asLong(), post.get("title").stringValue(), TOP_PLAYS),
				operator.username());
	}

	private static ApiSession signIn(AppFromJar app, Account account) {
		return ApiSession.signIn(app.baseUrl(), account.email(), account.password());
	}

	/** Asks {@code check} every {@link #POLL_INTERVAL} until it gives a value; gives up after {@link #WAIT_LIMIT}. */
	private static <T> T awaitWithin(String awaited, Supplier<Optional<T>> check) throws InterruptedException {
		Instant giveUp = Instant.now().plus(WAIT_LIMIT);
		while (Instant.now().isBefore(giveUp)) {
			Optional<T> found = check.get();
			if (found.isPresent()) {
				return found.get();
			}
			Thread.sleep(POLL_INTERVAL);
		}
		throw new IllegalStateException("Waited " + WAIT_LIMIT.toSeconds() + " seconds for " + awaited);
	}

	/** The Handle's latest Run once the scheduler has run it to its end. */
	private static Optional<JsonNode> latestRunEnded(ApiSession admin, long handleId) {
		JsonNode latest = admin.get("/api/handles/" + handleId + "/runs").get(0);
		String status = latest.get("status").stringValue();
		return "QUEUED".equals(status) || "RUNNING".equals(status) ? Optional.empty() : Optional.of(latest);
	}

	/** The id of the Failed Run's Alert, once the alert timer has raised it. */
	private static Optional<Long> failedRunAlert(ApiSession admin) {
		for (JsonNode alert : admin.get("/api/alerts")) {
			if ("FAILED_RUN".equals(alert.get("kind").stringValue())) {
				return Optional.of(alert.get("id").asLong());
			}
		}
		return Optional.empty();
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
}
