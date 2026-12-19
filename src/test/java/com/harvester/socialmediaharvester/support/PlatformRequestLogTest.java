package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The file {@code scripts/start-mocked-app-for-agents} keeps of every request its Platform API stub answers. */
class PlatformRequestLogTest {

	@TempDir
	Path work;

	@Test
	void eachRequestTheStubAnswersIsALineWithItsMethodPathQueryAndAnswerStatus() throws Exception {
		Path log = work.resolve("platform-requests.log");
		try (PlatformApiStub stub = new PlatformApiStub(new PlatformRequestLog(log))) {
			stub.enqueueRecorded("youtube/channels-for-handle-known.json");
			stub.answerAlways("/standing", "id", "youtube/channels-by-id.json");

			send(stub, "GET", "/youtube/v3/channels?forHandle=%40NBA&part=id");
			send(stub, "POST", "/nothing-queued");
			send(stub, "GET", "/standing?fields=id");
		}

		assertThat(Files.readAllLines(log)).containsExactly(
				"GET /youtube/v3/channels?forHandle=%40NBA&part=id 200",
				"POST /nothing-queued 500",
				"GET /standing?fields=id 200");
	}

	private static void send(PlatformApiStub stub, String method, String target)
			throws IOException, InterruptedException {
		try (HttpClient client = HttpClient.newHttpClient()) {
			client.send(HttpRequest.newBuilder(URI.create(stub.baseUrl() + target))
					.method(method, HttpRequest.BodyPublishers.noBody()).build(),
					HttpResponse.BodyHandlers.discarding());
		}
	}
}
