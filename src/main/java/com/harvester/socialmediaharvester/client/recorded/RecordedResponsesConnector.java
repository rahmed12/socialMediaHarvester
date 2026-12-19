package com.harvester.socialmediaharvester.client.recorded;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.reactivestreams.Publisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.client.reactive.AbstractClientHttpRequest;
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
 * Sends nothing: answers each request from the recording {@link RecordedRoutes} picks, its date-times all moved so
 * the newest is a day old and the default Tracking Window collects them, or fails with {@link NoRecordingException}.
 */
public class RecordedResponsesConnector implements ClientHttpConnector {

	private static final Logger log = LoggerFactory.getLogger(RecordedResponsesConnector.class);
	/** Every recorded date-time is UTC, given as {@code 2025-12-31T18:00:05Z} or {@code ...+0000}. */
	private static final Pattern RECORDED_DATE_TIME =
			Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?=Z|\\+0000)");
	private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private final RecordedRoutes routes = new RecordedRoutes();
	private final Map<String, byte[]> recordings;

	public RecordedResponsesConnector(Clock clock) {
		Map<String, String> recorded = routes.recordings()
				.collect(Collectors.toUnmodifiableMap(Function.identity(), Recordings::read));
		LocalDateTime dayBeforeNow = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).minusDays(1)
				.truncatedTo(ChronoUnit.SECONDS);
		Duration offset = Duration.between(newestDateTime(recorded.values()), dayBeforeNow);
		recordings = recorded.entrySet().stream()
				.collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> shifted(entry.getValue(), offset)));
	}

	@Override
	public Mono<ClientHttpResponse> connect(HttpMethod method, URI uri,
			Function<? super ClientHttpRequest, Mono<Void>> requestCallback) {
		return Mono.defer(() -> {
			UnsentRequest request = new UnsentRequest(method, uri);
			return requestCallback.apply(request).then(Mono.fromSupplier(() -> answer(request)));
		});
	}

	private ClientHttpResponse answer(UnsentRequest request) {
		String call = request.getMethod().name() + " " + RedactingHttpLogFilter.redact(request.getURI());
		RecordedRoute route = routes.routeFor(request.getMethod(), request.getURI(), request.formBody())
				.orElseThrow(() -> noRecording(call));
		log.info("Answered {} from recording {}{}; nothing was sent", call, Recordings.DIRECTORY, route.recording());
		return new RecordedResponse(HttpStatusCode.valueOf(route.status()), recordings.get(route.recording()));
	}

	private static NoRecordingException noRecording(String call) {
		log.warn("No recording for {}; nothing was sent. Add one to {}", call, RecordedRoutes.class.getName());
		return new NoRecordingException(call);
	}

	private static LocalDateTime newestDateTime(Collection<String> bodies) {
		return bodies.stream()
				.flatMap(RecordedResponsesConnector::dateTimesIn)
				.max(Comparator.naturalOrder())
				.orElseThrow();
	}

	private static Stream<LocalDateTime> dateTimesIn(String body) {
		return RECORDED_DATE_TIME.matcher(body).results().map(MatchResult::group)
				.map(text -> LocalDateTime.parse(text, DATE_TIME));
	}

	private static byte[] shifted(String body, Duration offset) {
		return RECORDED_DATE_TIME.matcher(body)
				.replaceAll(match -> LocalDateTime.parse(match.group(), DATE_TIME).plus(offset).format(DATE_TIME))
				.getBytes(StandardCharsets.UTF_8);
	}

	/** The request as the client writes it, kept instead of sent, so a route can read a form body's fields. */
	private static final class UnsentRequest extends AbstractClientHttpRequest {

		private final HttpMethod method;
		private final URI uri;
		private String body = "";

		UnsentRequest(HttpMethod method, URI uri) {
			this.method = method;
			this.uri = uri;
		}

		/** The body if it is a form, whose fields select a recording as query parameters do; otherwise none. */
		String formBody() {
			return MediaType.APPLICATION_FORM_URLENCODED.isCompatibleWith(getHeaders().getContentType()) ? body : null;
		}

		@Override
		public HttpMethod getMethod() {
			return method;
		}

		@Override
		public URI getURI() {
			return uri;
		}

		@Override
		public DataBufferFactory bufferFactory() {
			return DefaultDataBufferFactory.sharedInstance;
		}

		@Override
		public <T> T getNativeRequest() {
			throw new UnsupportedOperationException("A recorded response has no native request: nothing is sent");
		}

		@Override
		public Mono<Void> writeWith(Publisher<? extends DataBuffer> written) {
			return doCommit(() -> DataBufferUtils.join(written).doOnNext(this::keep).then());
		}

		private void keep(DataBuffer written) {
			body = written.toString(StandardCharsets.UTF_8);
			DataBufferUtils.release(written);
		}

		@Override
		public Mono<Void> writeAndFlushWith(Publisher<? extends Publisher<? extends DataBuffer>> written) {
			return writeWith(Flux.from(written).concatMap(Flux::from));
		}

		@Override
		public Mono<Void> setComplete() {
			return doCommit();
		}

		@Override
		protected void applyHeaders() {
		}

		@Override
		protected void applyCookies() {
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
