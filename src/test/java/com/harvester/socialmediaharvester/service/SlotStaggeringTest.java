package com.harvester.socialmediaharvester.service;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.HandleRows;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;

/**
 * Slot staggering (ADR 0008). YouTube's scheduled runs may use 9,000 units a day (10,000 minus the 10% reserve) and
 * its day is cut into 144 slots of 10 minutes, so each slot owns 62.5 units. Its default schedule is every day at
 * 09:00 UTC; the clock stands at 2026-01-01T00:00Z.
 */
@AppTest
class SlotStaggeringTest {

	private static final Instant EARLIER = Instant.parse("2025-12-30T09:00:00Z");
	private static final Instant LATER = Instant.parse("2025-12-31T09:00:00Z");

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	HandleRows handleRows;

	@Test
	void newHandlesArePlacedAtTheLeastBusyPoint() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long brand = addBrand(admin, "NBA");

		List<Long> handles = List.of(youTubeHandle(admin, brand, "@NBA", "UCnba"),
				youTubeHandle(admin, brand, "@NBATV", "UCnbatv"), youTubeHandle(admin, brand, "@WNBA", "UCwnba"));

		assertAssigned(admin, handles.get(0), "09:00", "2026-01-01T09:00:00Z");
		assertAssigned(admin, handles.get(1), "09:10", "2026-01-01T09:10:00Z");
		assertAssigned(admin, handles.get(2), "09:20", "2026-01-01T09:20:00Z");
	}

	@Test
	void anEditedTimeWhoseSlotIsFullMovesToTheFirstSlotWithRoomAndTheTabShowsIt() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long brand = addBrand(admin, "NBA");
		long nba = youTubeHandle(admin, brand, "@NBA", "UCnba");
		long nbaTv = youTubeHandle(admin, brand, "@NBATV", "UCnbatv");
		handleRows.recordCompletedRun(nba, 40, LATER).block();
		handleRows.recordCompletedRun(nbaTv, 30, LATER).block();

		save(admin, nbaTv, List.of("09:05", "15:00"))
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.times").isEqualTo(List.of("09:10", "15:00"))
				.jsonPath("$.nextRunAt").isEqualTo("2026-01-01T09:10:00Z")
				.jsonPath("$.pushedTimes.length()").isEqualTo(1)
				.jsonPath("$.pushedTimes[0].requested").isEqualTo("09:05")
				.jsonPath("$.pushedTimes[0].assigned").isEqualTo("09:10")
				.jsonPath("$.pushedTimes[0].pushedAt").isEqualTo("2026-01-01T00:00:00Z");
		signedInAs(Role.VIEWER).get().uri("/api/handles/{id}/schedule", nbaTv).exchange()
				.expectBody()
				.jsonPath("$.times").isEqualTo(List.of("09:10", "15:00"))
				.jsonPath("$.pushedTimes[0].requested").isEqualTo("09:05");

		save(admin, nbaTv, List.of("09:10", "15:00"))
				.expectBody().jsonPath("$.pushedTimes[0].requested").isEqualTo("09:05");
		save(admin, nbaTv, List.of("15:00"))
				.expectBody()
				.jsonPath("$.times").isEqualTo(List.of("15:00"))
				.jsonPath("$.pushedTimes.length()").isEqualTo(0);
	}

	@Test
	void aManualRunWithALongerTrackingWindowDoesNotSetTheExpectedCostOfScheduledRuns() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long brand = addBrand(admin, "NBA");
		long nba = youTubeHandle(admin, brand, "@NBA", "UCnba");
		long wnba = youTubeHandle(admin, brand, "@WNBA", "UCwnba");
		handleRows.recordCompletedRun(nba, 40, LATER).block();
		handleRows.recordCompletedRun(wnba, 10, EARLIER).block();
		handleRows.recordCompletedManualRun(wnba, 50, 90, LATER).block();

		save(admin, wnba, List.of("09:00"))
				.expectBody()
				.jsonPath("$.times").isEqualTo(List.of("09:00"))
				.jsonPath("$.pushedTimes.length()").isEqualTo(0);
	}

	@Test
	void aHandleIsExpectedToCostWhatItsLastCompletedRunCostOrElseThePlatformAverage() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long brand = addBrand(admin, "NBA");
		long nba = youTubeHandle(admin, brand, "@NBA", "UCnba");
		long nbaTv = youTubeHandle(admin, brand, "@NBATV", "UCnbatv");
		long wnba = youTubeHandle(admin, brand, "@WNBA", "UCwnba");
		handleRows.recordCompletedRun(nba, 40, LATER).block();
		handleRows.recordCompletedRun(nbaTv, 20, LATER).block();

		save(admin, wnba, List.of("09:00"))
				.expectBody().jsonPath("$.times").isEqualTo(List.of("09:10"));

		handleRows.recordCompletedRun(wnba, 50, EARLIER).block();
		handleRows.recordCompletedRun(wnba, 10, LATER).block();
		save(admin, wnba, List.of("09:00"))
				.expectBody()
				.jsonPath("$.times").isEqualTo(List.of("09:00"))
				.jsonPath("$.pushedTimes.length()").isEqualTo(0);
	}

	private void assertAssigned(WebTestClient client, long handle, String time, String nextRunAt) {
		client.get().uri("/api/handles/{id}/schedule", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.times").isEqualTo(List.of(time))
				.jsonPath("$.nextRunAt").isEqualTo(nextRunAt)
				.jsonPath("$.pushedTimes.length()").isEqualTo(0);
	}

	private static WebTestClient.ResponseSpec save(WebTestClient client, long handle, List<String> times) {
		return client.put().uri("/api/handles/{id}/schedule", handle).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("times", times, "dayRule", "EVERY_DAY")).exchange();
	}

	private long youTubeHandle(WebTestClient admin, long brand, String name, String channelId) {
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json",
				answer -> answer.replace("UCWJ2lWNubArHWmf3FIHbfcQ", channelId));
		Map<?, ?> handle = admin.post().uri("/api/brands/{id}/handles", brand).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) handle.get("id")).longValue();
	}

	private static long addBrand(WebTestClient admin, String name) {
		Map<?, ?> brand = admin.post().uri("/api/brands").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) brand.get("id")).longValue();
	}

	private WebTestClient signedInAs(Role role) {
		return signIn.asA(role).mutateWith(csrf());
	}
}
