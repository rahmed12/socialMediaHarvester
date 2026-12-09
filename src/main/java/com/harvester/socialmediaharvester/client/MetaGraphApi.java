package com.harvester.socialmediaharvester.client;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.exception.PlatformRateLimitReachedException;
import com.harvester.socialmediaharvester.exception.SystemCredentialFailedException;
import com.harvester.socialmediaharvester.model.ReportedUsage;
import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Mono;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Calls to Meta's Graph API, shared by the Meta Platforms (Instagram, Facebook) without either importing the other.
 * The token goes in the {@code Authorization} header, never in the URL; with the app secret set, every call carries
 * Meta's {@code appsecret_proof} for that token. Every answer, an error included, comes back as a {@link Answer}
 * with the usage Meta reported in its headers.
 */
public class MetaGraphApi {

	/** The variable holding Facebook's System User token, which Instagram falls back to without its own. */
	public static final String SYSTEM_USER_TOKEN_VARIABLE = "PLATFORM_SEC_FB_SYSTEM_USER_TOKEN";

	/** The variable holding the Meta app secret. */
	public static final String APP_SECRET_VARIABLE = "PLATFORM_SEC_FB_APP_SECRET";

	private static final int CALL_COST = 1;
	private static final String APP_USAGE_HEADER = "X-App-Usage";
	private static final String BUSINESS_USAGE_HEADER = "X-Business-Use-Case-Usage";
	private static final String HMAC = "HmacSHA256";
	private static final DateTimeFormatter META_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ssXX");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final String platformName;
	private final String apiVersion;
	private final Secret appSecret;
	private final PlatformCalls calls;
	private final WebClient graph;

	/**
	 * @param apiVersion the version every call names, as the first segment of its path
	 * @param appSecret the Meta app secret, or {@code null} or blank to send no {@code appsecret_proof}
	 * @param calls the Platform's retry settings, for the calls safe to repeat
	 * @param graph the Graph API at its base URL without the version, built with the Platform's {@code calls.timeout}
	 */
	public MetaGraphApi(String platformName, String apiVersion, Secret appSecret, PlatformCalls calls,
			WebClient graph) {
		this.platformName = platformName;
		this.apiVersion = apiVersion;
		this.appSecret = appSecret;
		this.calls = calls;
		this.graph = graph;
	}

	/** The Graph API version every call names, such as {@code v27.0}. */
	public String version() {
		return apiVersion;
	}

	/**
	 * Makes {@code call} once {@code rateLimit} allows it, charged as one call (Meta's Rate Limit is reported, not
	 * counted in units), and passes on the usage Meta reports with the answer. Fails with
	 * {@link PlatformRateLimitReachedException}, making no call, when the counter refuses.
	 */
	public Mono<Answer> charged(RateLimitCounter rateLimit, Supplier<Mono<Answer>> call) {
		return rateLimit.charge(CALL_COST)
				.flatMap(allowed -> allowed ? call.get()
						: Mono.error(new PlatformRateLimitReachedException(platformName)))
				.flatMap(answer -> answer.usage() == null ? Mono.just(answer)
						: rateLimit.reportUsage(answer.usage()).thenReturn(answer));
	}

	/** A time as Meta writes it, such as {@code 2025-12-31T22:15:00+0000}, or empty when it isn't one. */
	public static Optional<Instant> time(String text) {
		if (text == null) {
			return Optional.empty();
		}
		try {
			return Optional.of(OffsetDateTime.parse(text, META_TIME).toInstant());
		}
		catch (DateTimeParseException ex) {
			return Optional.empty();
		}
	}

	/**
	 * {@code GET /<path>?<query>} with {@code token}, retrying temporary failures as the Platform's settings say. An
	 * error Meta answers with (a 4xx) is an {@link Answer} too, so its reported usage is kept; fails with
	 * {@link PlatformCallFailedException} when Meta can't be reached or keeps failing.
	 *
	 * @param path the node or edge, such as {@code 1234567890/feed}; each segment is encoded
	 */
	public Mono<Answer> get(String path, Map<String, String> query, Secret token) {
		return Mono.defer(() -> {
			Map<String, String> params = new LinkedHashMap<>(query);
			if (hasAppSecret()) {
				params.put("appsecret_proof", appSecretProof(token, appSecret));
			}
			Map<String, Object> variables = new LinkedHashMap<>();
			Mono<Answer> request = graph.get()
					.uri(uri -> {
						uri.pathSegment(apiVersion);
						int segment = 0;
						for (String part : path.split("/")) {
							uri.pathSegment("{s" + segment + "}");
							variables.put("s" + segment++, part);
						}
						int param = 0;
						for (Map.Entry<String, String> entry : params.entrySet()) {
							uri.queryParam(entry.getKey(), "{q" + param + "}");
							variables.put("q" + param++, entry.getValue());
						}
						return uri.build(variables);
					})
					.header(HttpHeaders.AUTHORIZATION, "Bearer " + token.reveal())
					.retrieve()
					.toEntity(JsonNode.class)
					.map(MetaGraphApi::answered);
			return answer(request);
		});
	}

	/**
	 * {@code POST /oauth/access_token} with {@code form} in the body, never the address, since it carries the app
	 * secret and a code or token. Answers like {@link #get}.
	 */
	public Mono<Answer> requestToken(Map<String, String> form) {
		return Mono.defer(() -> {
			MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
			form.forEach(body::add);
			Mono<Answer> request = graph.post()
					.uri(uri -> uri.pathSegment(apiVersion, "oauth", "access_token").build())
					.body(BodyInserters.fromFormData(body))
					.retrieve()
					.toEntity(JsonNode.class)
					.map(MetaGraphApi::answered);
			return answer(request);
		});
	}

	/** Retried as the Platform's settings say; Meta's refusal is an {@link Answer} too. */
	private Mono<Answer> answer(Mono<Answer> request) {
		return calls.call(request)
				.onErrorResume(MetaGraphApi::isMetaError, failure -> Mono.just(refused(failure)))
				.onErrorMap(failure -> failure instanceof WebClientException || failure instanceof TimeoutException,
						failure -> new PlatformCallFailedException(platformName, failure));
	}

	private boolean hasAppSecret() {
		return appSecret != null && appSecret.reveal() != null && !appSecret.reveal().isBlank();
	}

	private static Answer answered(ResponseEntity<JsonNode> answer) {
		return new Answer(answer.getBody(), usage(answer.getHeaders()), null);
	}

	/** Meta answers its errors with a 4xx status and an {@code error} object; a 5xx outlasting the retries fails. */
	private static boolean isMetaError(Throwable failure) {
		return failure instanceof WebClientResponseException answer && answer.getStatusCode().is4xxClientError();
	}

	private static Answer refused(Throwable failure) {
		WebClientResponseException answer = (WebClientResponseException) failure;
		return new Answer(null, usage(answer.getHeaders()),
				Error.of(answer.getStatusCode().value(), readJson(answer.getResponseBodyAsString())));
	}

	/**
	 * The highest share of each kind Meta reported: the app's {@code X-App-Usage}, such as
	 * {@code {"call_count":28,"total_time":25,"total_cputime":25}}, and, for calls made with a Page token, the
	 * {@code X-Business-Use-Case-Usage} of each business, such as {@code {"1234":[{"type":"pages","call_count":3,
	 * "total_cputime":1,"total_time":2}]}}. {@code null} when Meta reported neither.
	 */
	static ReportedUsage usage(HttpHeaders headers) {
		ReportedUsage usage = null;
		JsonNode app = readJson(headers.getFirst(APP_USAGE_HEADER));
		if (app.isObject()) {
			usage = highest(usage, app);
		}
		JsonNode businesses = readJson(headers.getFirst(BUSINESS_USAGE_HEADER));
		if (businesses.isObject()) {
			for (JsonNode business : businesses.values()) {
				for (JsonNode useCase : business) {
					if (useCase.isObject()) {
						usage = highest(usage, useCase);
					}
				}
			}
		}
		return usage;
	}

	private static ReportedUsage highest(ReportedUsage sofar, JsonNode report) {
		ReportedUsage reported = new ReportedUsage(report.path("call_count").asInt(0),
				report.path("total_time").asInt(0), report.path("total_cputime").asInt(0));
		if (sofar == null) {
			return reported;
		}
		return new ReportedUsage(Math.max(sofar.callCount(), reported.callCount()),
				Math.max(sofar.totalTime(), reported.totalTime()),
				Math.max(sofar.totalCpuTime(), reported.totalCpuTime()));
	}

	private static JsonNode readJson(String text) {
		if (text == null) {
			return JSON.missingNode();
		}
		try {
			return JSON.readTree(text);
		}
		catch (JacksonException ex) {
			return JSON.missingNode();
		}
	}

	/** Meta's proof that the caller holds the app secret: HMAC-SHA256 of the token, keyed with the app secret. */
	private static String appSecretProof(Secret token, Secret appSecret) {
		try {
			Mac mac = Mac.getInstance(HMAC);
			mac.init(new SecretKeySpec(appSecret.reveal().getBytes(StandardCharsets.UTF_8), HMAC));
			return HexFormat.of().formatHex(mac.doFinal(token.reveal().getBytes(StandardCharsets.UTF_8)));
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Could not compute the appsecret_proof", ex);
		}
	}

	/**
	 * One Graph API answer: its body when Meta answered, or its {@link Error} when it refused the call.
	 *
	 * @param usage the usage Meta reported with it, or {@code null} when it reported none
	 */
	public record Answer(JsonNode body, ReportedUsage usage, Error error) {

		public boolean refused() {
			return error != null;
		}
	}

	/**
	 * Meta's error object: its documented codes, its type, its message and the {@code fbtrace_id} Meta support asks
	 * for. Meta's message text can quote the request back, so it is kept only through {@link PlatformErrorText},
	 * which leaves out one that names a credential or holds anything token-like.
	 *
	 * @param type Meta's error type, such as {@code OAuthException}, or {@code ""}
	 * @param message Meta's message, safe to log, or {@code ""}
	 * @param fbtraceId Meta's trace id for the call, or {@code ""}
	 */
	public record Error(int status, int code, int subcode, String type, String message, String fbtraceId) {

		private static final int APPLICATION_REQUEST_LIMIT = 4;

		static Error of(int status, JsonNode body) {
			JsonNode error = body.path("error");
			return new Error(status, error.path("code").asInt(0), error.path("error_subcode").asInt(0),
					PlatformErrorText.identifier(error.path("type").asString("")),
					PlatformErrorText.message(error.path("message").asString("")),
					PlatformErrorText.identifier(error.path("fbtrace_id").asString("")));
		}

		/** Code 4: the app's hourly Rate Limit is used up, for every Handle at once. */
		public boolean isApplicationRequestLimit() {
			return code == APPLICATION_REQUEST_LIMIT;
		}

		/**
		 * The Rate Limit codes: the app's (4), the user's (17), a Page's (32), a call type's (613), and the business
		 * use case ones (80001 Pages to 80014 Instagram).
		 */
		public boolean isRateLimit() {
			return code == APPLICATION_REQUEST_LIMIT || code == 17 || code == 32 || code == 613
					|| (code >= 80001 && code <= 80014);
		}

		/** The token is invalid or expired (190, 102), or lacks a permission (10, 200 to 299). */
		public boolean isCredentialRefused() {
			return isTokenInvalid() || code == 10 || (code >= 200 && code <= 299);
		}

		/** The token is invalid, expired or withdrawn by its owner: OAuthException 190, or the older 102. */
		public boolean isTokenInvalid() {
			return code == 190 || code == 102;
		}

		/**
		 * The failure a refusal is that the Platform has no meaning of its own for: our System Credential refused,
		 * or any other error, with what Meta said about it (its message only when {@link PlatformErrorText} finds it
		 * safe to log).
		 */
		public PlatformCallFailedException failure(String platformName) {
			return failure(platformName, SYSTEM_USER_TOKEN_VARIABLE);
		}

		/** As {@link #failure(String)}, naming where the Platform's System User token comes from. */
		public PlatformCallFailedException failure(String platformName, String tokenVariables) {
			if (isCredentialRefused()) {
				return new SystemCredentialFailedException(platformName, "Meta refused the System User token ("
						+ tokenVariables + ") with error code " + code + saying());
			}
			return new PlatformCallFailedException(platformName, new IllegalStateException("Graph API answered "
					+ status + " with error code " + code + ", subcode " + subcode + ", type " + orNone(type)
					+ ", fbtrace_id " + orNone(fbtraceId) + saying()));
		}

		private String saying() {
			return message.isEmpty() ? "" : ": " + message;
		}

		private static String orNone(String value) {
			return value.isEmpty() ? "none" : value;
		}
	}
}
