package com.harvester.socialmediaharvester.support;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

import mockwebserver3.Dispatcher;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;

/**
 * A local HTTP server standing in for Platform APIs: queue responses, errors or rate limits; inspect what was sent.
 * The harness {@linkplain #reset() resets} it before every app test.
 */
public final class PlatformApiStub implements AutoCloseable {

	/** The body of the answer to a request that arrives when no response is queued. */
	public static final String NOTHING_QUEUED = "The Platform API stub has no queued response";

	private final BlockingQueue<MockResponse> responses = new LinkedBlockingQueue<>();
	/** Answers by path and {@code fields}, kept across {@link #reset()}; see {@link #answerAlways}. */
	private final Map<String, MockResponse> standingAnswers = new ConcurrentHashMap<>();
	private final BlockingQueue<RecordedRequest> requests = new LinkedBlockingQueue<>();
	private final MockWebServer server = new MockWebServer();
	private final AtomicInteger requestsReceived = new AtomicInteger();

	/** Told of every request the stub answers, standing answers included, as it answers it. */
	@FunctionalInterface
	public interface Listener {

		Listener NONE = (method, target, status) -> {
		};

		/** {@code target} is the request's path and query as sent. */
		void answered(String method, String target, int status);
	}

	public PlatformApiStub() {
		this(Listener.NONE);
	}

	public PlatformApiStub(Listener listener) {
		server.setDispatcher(new Dispatcher() {
			@Override
			public MockResponse dispatch(RecordedRequest request) {
				MockResponse response = answer(request);
				listener.answered(request.getMethod(), request.getTarget(), response.getCode());
				return response;
			}
		});
		try {
			server.start();
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Could not start the Platform API stub", ex);
		}
	}

	private MockResponse answer(RecordedRequest request) {
		MockResponse standing = standingAnswers.get(
				standingKey(request.getUrl().encodedPath(), request.getUrl().queryParameter("fields")));
		if (standing != null) {
			return standing;
		}
		requests.add(request);
		requestsReceived.incrementAndGet();
		MockResponse response = responses.poll();
		return response != null ? response : new MockResponse.Builder().code(500).body(NOTHING_QUEUED).build();
	}

	public String baseUrl() {
		String url = server.url("/").toString();
		return url.substring(0, url.length() - 1);
	}

	public void enqueue(MockResponse response) {
		responses.add(response);
	}

	/**
	 * Always answers {@code path} with these {@code fields} with recorded 200 JSON, for a once-per-start call.
	 * These are neither counted nor {@linkplain #takeRequest() taken}, and the answer outlives {@link #reset()}.
	 */
	public void answerAlways(String path, String fields, String recording) {
		standingAnswers.put(standingKey(path, fields), recorded(recording, UnaryOperator.identity(), 200, Map.of()));
	}

	private static String standingKey(String path, String fields) {
		return path + "?fields=" + fields;
	}

	/**
	 * Queues a recorded Platform response from {@code src/test/resources/platform-responses}, such as
	 * {@code youtube/channels-for-handle-known.json}, answered as 200 JSON.
	 */
	public void enqueueRecorded(String recording) {
		enqueueRecorded(recording, UnaryOperator.identity());
	}

	/**
	 * Queues a recorded response changed by {@code edit} first, for an answer the Platform gives too rarely to
	 * record (a value in an unexpected form, the same item twice).
	 */
	public void enqueueRecorded(String recording, UnaryOperator<String> edit) {
		enqueue(recorded(recording, edit, 200, Map.of()));
	}

	/**
	 * Queues a recorded response with this status and extra headers, such as a Platform's error answer or Meta's
	 * {@code X-App-Usage} header.
	 */
	public void enqueueRecorded(String recording, int status, Map<String, String> headers) {
		enqueue(recorded(recording, UnaryOperator.identity(), status, headers));
	}

	/** Queues a recorded error answer, such as {@code youtube/error-invalid-credentials.json} with status 401. */
	public void enqueueRecordedError(String recording, int status) {
		enqueueRecorded(recording, status, Map.of());
	}

	private static MockResponse recorded(String recording, UnaryOperator<String> edit, int status,
			Map<String, String> headers) {
		String resource = "platform-responses/" + recording;
		try (InputStream body = PlatformApiStub.class.getClassLoader().getResourceAsStream(resource)) {
			if (body == null) {
				throw new IllegalArgumentException("No recorded response " + resource);
			}
			MockResponse.Builder response = new MockResponse.Builder().code(status)
					.addHeader("Content-Type", "application/json; charset=UTF-8")
					.body(edit.apply(new String(body.readAllBytes(), StandardCharsets.UTF_8)));
			headers.forEach(response::addHeader);
			return response.build();
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Could not read " + resource, ex);
		}
	}

	public RecordedRequest takeRequest() throws InterruptedException {
		RecordedRequest request = requests.poll(5, TimeUnit.SECONDS);
		if (request == null) {
			throw new AssertionError("The Platform API stub received no request");
		}
		return request;
	}

	/** How many requests arrived since the last {@link #reset()}, taken or not. */
	public int requestsReceived() {
		return requestsReceived.get();
	}

	/** Drops queued responses and requests no test has taken. */
	public void reset() {
		responses.clear();
		requests.clear();
		requestsReceived.set(0);
	}

	@Override
	public void close() {
		server.close();
	}
}
