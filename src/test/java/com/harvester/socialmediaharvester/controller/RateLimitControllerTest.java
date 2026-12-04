package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeAnalyticsSettings;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeSettings;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;

/** The Rate Limits screen's API: used, cap and reserve of the current day per Platform, for Operators and Admins. */
@AppTest
class RateLimitControllerTest {

	@Autowired
	SignIn signIn;

	@Autowired
	ManualRuns manualRuns;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	YouTubeSettings youTubeSettings;

	@Autowired
	YouTubeAnalyticsSettings analyticsSettings;

	@ParameterizedTest
	@EnumSource(value = Role.class, names = { "OPERATOR", "ADMIN" })
	void showsTheUnitsTodaysRunsUsedWithTheCapAndReserve(Role role) {
		runTheNbaHandleOnce();
		int cap = youTubeSettings.rateLimit().dailyCap();

		signIn.asA(role).get().uri("/api/rate-limits").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(2)
				.jsonPath("$[0].platform").isEqualTo("youtube")
				.jsonPath("$[0].platformName").isEqualTo("YouTube")
				.jsonPath("$[0].bucket").isEqualTo("data-api")
				// The Handle lookup's unit, then the run's four calls.
				.jsonPath("$[0].used").isEqualTo(5)
				.jsonPath("$[0].cap").isEqualTo(cap)
				.jsonPath("$[0].reserve").isEqualTo(cap * youTubeSettings.rateLimit().reservePercent() / 100)
				.jsonPath("$[0].resetsAt").isEqualTo("2026-01-01T08:00:00Z")
				// A plain Handle's run reads no Private Data: the Analytics API's own bucket is untouched.
				.jsonPath("$[1].bucket").isEqualTo("analytics-api")
				.jsonPath("$[1].used").isEqualTo(0)
				.jsonPath("$[1].cap").isEqualTo(analyticsSettings.rateLimit().dailyCap());
	}

	@Test
	void viewersMayNotSeeTheRateLimits() {
		signIn.asA(Role.VIEWER).get().uri("/api/rate-limits").exchange()
				.expectStatus().isForbidden();
	}

	private void runTheNbaHandleOnce() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		long handle = HandleControllerTest.addYouTubeHandle(admin, platformApi, addBrand(admin, "NBA"), "@NBA");
		for (String recording : List.of("channels-by-id.json", "playlist-items-page-1.json",
				"playlist-items-page-2.json", "videos.json")) {
			platformApi.enqueueRecorded("youtube/" + recording);
		}
		manualRuns.run(admin, handle);
	}
}
