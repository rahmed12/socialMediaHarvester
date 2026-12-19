package com.harvester.socialmediaharvester.client.recorded;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

class RecordedRoutesTest {

	// Only a test's PlatformApiStub serves these; under local no call needs them.
	static final Set<String> TEST_ONLY = Set.of(
			"facebook/error-application-request-limit.json",
			"facebook/error-insights-not-available.json",
			"facebook/error-invalid-access-token.json",
			"facebook/error-page-not-found.json",
			"facebook/error-unknown-alias.json",
			"facebook/post-insights.json",
			"instagram/error-application-request-limit.json",
			"instagram/error-insights-not-available.json",
			"instagram/error-invalid-access-token.json",
			"instagram/me-accounts-discovery-none.json",
			"instagram/me-accounts-discovery-page-1.json",
			"instagram/me-accounts-discovery-page-2.json",
			"instagram/me-accounts-discovery-two-accounts.json",
			"instagram/media-insights.json",
			"instagram/owner-account.json",
			"instagram/owner-media-page-1.json",
			"instagram/owner-media-page-2.json",
			"meta/error-code-expired.json",
			"meta/permissions-facebook-granted.json",
			"meta/permissions-facebook-without-insights.json",
			"meta/permissions-instagram-granted.json",
			"meta/permissions-instagram-without-insights.json",
			"youtube/error-invalid-credentials.json",
			"youtube/oauth-revoke-invalid-token.json",
			"youtube/oauth-token-invalid-grant.json",
			"youtube/oauth-token-without-analytics.json");

	private final Set<String> routed = new RecordedRoutes().recordings().collect(Collectors.toSet());

	@Test
	void everyRecordingIsNamedByARouteOrListedAsTestOnly() throws IOException, URISyntaxException {
		Set<String> unrouted = recordingFiles().stream()
				.filter(this::isUnrouted)
				.collect(Collectors.toCollection(TreeSet::new));

		assertThat(unrouted)
				.withFailMessage("No route in RecordedRoutes names %s, so under local its call gets \"No recording\";"
						+ " add a route in RecordedRoutes, or list it in RecordedRoutesTest.TEST_ONLY as test-only",
						unrouted)
				.isEmpty();
	}

	@Test
	void everyTestOnlyRecordingExists() throws IOException, URISyntaxException {
		assertThat(recordingFiles()).containsAll(TEST_ONLY);
	}

	@Test
	void noTestOnlyRecordingIsRouted() {
		assertThat(routed).doesNotContainAnyElementsOf(TEST_ONLY);
	}

	private boolean isUnrouted(String recording) {
		return !routed.contains(recording) && !TEST_ONLY.contains(recording);
	}

	private static Set<String> recordingFiles() throws IOException, URISyntaxException {
		Path directory = Path.of(Recordings.class.getClassLoader().getResource(Recordings.DIRECTORY).toURI());
		try (Stream<Path> files = Files.walk(directory)) {
			return files.filter(Files::isRegularFile)
					.map(file -> directory.relativize(file).toString().replace('\\', '/'))
					.collect(Collectors.toSet());
		}
	}
}
