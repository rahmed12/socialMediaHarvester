package com.harvester.socialmediaharvester.client.recorded;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.client.reactive.ClientHttpConnector;
import org.springframework.http.client.reactive.ClientHttpRequest;
import org.springframework.http.client.reactive.ClientHttpResponse;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import com.harvester.socialmediaharvester.client.RedactingHttpLogFilter;
import com.harvester.socialmediaharvester.exception.NoRecordingException;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * An HTTP connector that sends nothing: it answers each request from its recording, as {@link RecordedResponses}
 * picks it, or fails with {@link NoRecordingException}. Recordings are read once, here, so no call reads a file.
 */
public class RecordedResponsesConnector implements ClientHttpConnector {

	private static final Logger log = LoggerFactory.getLogger(RecordedResponsesConnector.class);
	private static final String RECORDINGS = "platform-responses/";

	private final Map<String, byte[]> recordings = RecordedResponses.ROUTES.stream()
			.map(RecordedRoute::recording)
			.distinct()
			.collect(Collectors.toUnmodifiableMap(Function.identity(), RecordedResponsesConnector::read));

	/** The request is never written, since nothing is sent. */
	@Override
	public Mono<ClientHttpResponse> connect(HttpMethod method, URI uri,
			Function<? super ClientHttpRequest, Mono<Void>> requestCallback) {
		return Mono.fromSupplier(() -> {
			String call = method.name() + " " + RedactingHttpLogFilter.redact(uri);
			RecordedRoute route = RecordedResponses.routeFor(method, uri).orElseThrow(() -> {
				log.warn("No recording for {}; nothing was sent. Add one to {}", call,
						RecordedResponses.class.getName());
				return new NoRecordingException(call);
			});
			log.info("Answered {} from recording {}{}; nothing was sent", call, RECORDINGS, route.recording());
			return new RecordedResponse(HttpStatusCode.valueOf(route.status()), recordings.get(route.recording()));
		});
	}

	private static byte[] read(String recording) {
		try (InputStream body = RecordedResponsesConnector.class.getClassLoader()
				.getResourceAsStream(RECORDINGS + recording)) {
			if (body == null) {
				throw new IllegalStateException("No recorded response " + RECORDINGS + recording);
			}
			return body.readAllBytes();
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Could not read " + RECORDINGS + recording, ex);
		}
	}

	/** One recording as a JSON answer. */
	private record RecordedResponse(HttpStatusCode getStatusCode, byte[] body) implements ClientHttpResponse {

		@Override
		public HttpHeaders getHeaders() {
			HttpHeaders headers = new HttpHeaders();
			headers.setContentType(MediaType.APPLICATION_JSON);
			return headers;
		}

		@Override
		public MultiValueMap<String, ResponseCookie> getCookies() {
			return new LinkedMultiValueMap<>();
		}

		@Override
		public Flux<DataBuffer> getBody() {
			return Flux.defer(() -> Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(body)));
		}
	}
}
