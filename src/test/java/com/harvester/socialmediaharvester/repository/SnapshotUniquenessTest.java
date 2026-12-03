package com.harvester.socialmediaharvester.repository;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.HandleSnapshot;
import com.harvester.socialmediaharvester.model.MetricSnapshot;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;

import reactor.test.StepVerifier;

/**
 * The database keeps at most one Metric Snapshot per Post, Collection Run and label, and one Handle Snapshot per
 * Handle, Collection Run and label, so a retried write never counts twice.
 */
@AppTest
class SnapshotUniquenessTest {

	@Autowired
	SignIn signIn;

	@Autowired
	ManualRuns manualRuns;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	MetricSnapshotRepository metricSnapshots;

	@Autowired
	HandleSnapshotRepository handleSnapshots;

	@BeforeEach
	void collectTheNbaHandleOnce() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		Map<?, ?> brand = admin.post().uri("/api/brands").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", "NBA")).exchange()
				.expectBody(Map.class).returnResult().getResponseBody();
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json");
		Map<?, ?> handle = admin.post().uri("/api/brands/{id}/handles", brand.get("id"))
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", "@NBA")).exchange()
				.expectBody(Map.class).returnResult().getResponseBody();
		for (String recording : List.of("channels-by-id.json", "playlist-items-page-1.json",
				"playlist-items-page-2.json", "videos.json")) {
			platformApi.enqueueRecorded("youtube/" + recording);
		}
		manualRuns.run(admin, ((Number) handle.get("id")).longValue());
	}

	@Test
	void aSecondMetricSnapshotOfAPostInTheSameRunWithTheSameLabelIsRefused() {
		MetricSnapshot first = metricSnapshots.findAll().blockFirst();
		MetricSnapshot again = new MetricSnapshot(null, first.postId(), first.collectionRunId(), first.label(),
				first.rawPayloadId(), first.observedAt(), 1L, null, null, null, null, null, null, null, null);

		StepVerifier.create(metricSnapshots.save(again))
				.expectError(DataIntegrityViolationException.class)
				.verify();
	}

	@Test
	void aSecondHandleSnapshotInTheSameRunWithTheSameLabelIsRefused() {
		HandleSnapshot first = handleSnapshots.findAll().blockFirst();
		HandleSnapshot again = new HandleSnapshot(null, first.handleId(), first.collectionRunId(), first.label(),
				first.rawPayloadId(), first.observedAt(), 1L, 1L);

		StepVerifier.create(handleSnapshots.save(again))
				.expectError(DataIntegrityViolationException.class)
				.verify();
	}
}
