package com.harvester.socialmediaharvester.platform.instagram;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.TimeoutException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.exception.SystemCredentialFailedException;
import com.harvester.socialmediaharvester.model.ReportedUsage;
import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Mono;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Calls to the Meta Graph API through our own Instagram professional account, with the System User token (a System
 * Credential) in the {@code Authorization} header, never in the URL. Every answer, an error included, comes back as
 * a {@link GraphAnswer} with the usage Meta reported in its {@code X-App-Usage} header.
 */
class InstagramGraphApi {

	static final String DISPLAY_NAME = "Instagram";

	private static final String USAGE_HEADER = "X-App-Usage";
	private static final String HMAC = "HmacSHA256";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final InstagramSettings settings;
	private final WebClient graph;
	private final String appSecretProof;

	InstagramGraphApi(InstagramSettings settings, WebClient.Builder webClients) {
		this.settings = settings;
		this.graph = webClients.clone().baseUrl(settings.baseUrl() + "/" + settings.apiVersion()).build();
		this.appSecretProof = settings.hasSystemCredential() && settings.hasAppSecret()
				? appSecretProof(settings.systemUserToken(), settings.appSecret())
				: null;
	}

	/** The Graph API version every call names, such as {@code v27.0}. */
	String version() {
		return settings.apiVersion();
	}

	/**
	 * {@code GET /<our account>?fields=<fields>}, retrying temporary failures as Instagram's settings say. An error
	 * Meta answers with is a {@link GraphAnswer} too, so its reported usage is kept; fails with
	 * {@link SystemCredentialFailedException} when the System Credential isn't set, and with
	 * {@link PlatformCallFailedException} when Meta can't be reached or keeps failing.
	 */
	Mono<GraphAnswer> discover(String fields) {
		return Mono.defer(() -> {
			if (!settings.hasSystemCredential()) {
				return Mono.error(new SystemCredentialFailedException(DISPLAY_NAME,
						"set " + InstagramSettings.DISCOVERY_ACCOUNT_VARIABLE + " and "
								+ InstagramSettings.SYSTEM_USER_TOKEN_VARIABLE));
			}
			Mono<GraphAnswer> request = graph.get()
					.uri(uri -> {
						uri.path("/{account}").queryParam("fields", "{fields}");
						if (appSecretProof != null) {
							uri.queryParam("appsecret_proof", "{proof}");
						}
						return uri.build(Map.of("account", settings.discoveryAccountId(), "fields", fields, "proof",
								appSecretProof == null ? "" : appSecretProof));
					})
					.header(HttpHeaders.AUTHORIZATION, "Bearer " + settings.systemUserToken().reveal())
					.retrieve()
					.toEntity(JsonNode.class)
					.map(InstagramGraphApi::answered);
			return settings.calls().call(request)
					.onErrorResume(InstagramGraphApi::isMetaError, failure -> Mono.just(refused(failure)))
					.onErrorMap(failure -> failure instanceof WebClientException || failure instanceof TimeoutException,
							failure -> new PlatformCallFailedException(DISPLAY_NAME, failure));
		});
	}

	private static GraphAnswer answered(ResponseEntity<JsonNode> answer) {
		return new GraphAnswer(answer.getBody(), usage(answer.getHeaders()), null);
	}

	/** Meta answers its errors with a 4xx status and an {@code error} object; a 5xx outlasting the retries fails. */
	private static boolean isMetaError(Throwable failure) {
		return failure instanceof WebClientResponseException answer && answer.getStatusCode().is4xxClientError();
	}

	private static GraphAnswer refused(Throwable failure) {
		WebClientResponseException answer = (WebClientResponseException) failure;
		return new GraphAnswer(null, usage(answer.getHeaders()),
				GraphError.of(answer.getStatusCode().value(), readJson(answer.getResponseBodyAsString())));
	}

	/** Meta's {@code X-App-Usage}, such as {@code {"call_count":28,"total_time":25,"total_cputime":25}}. */
	private static ReportedUsage usage(HttpHeaders headers) {
		String header = headers.getFirst(USAGE_HEADER);
		if (header == null) {
			return null;
		}
		JsonNode usage = readJson(header);
		if (!usage.isObject()) {
			return null;
		}
		return new ReportedUsage(usage.path("call_count").asInt(0), usage.path("total_time").asInt(0),
				usage.path("total_cputime").asInt(0));
	}

	private static JsonNode readJson(String text) {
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
	 * One Graph API answer: its body when Meta answered, or its {@link GraphError} when it refused the call.
	 *
	 * @param usage the usage Meta reported with it, or {@code null} when it reported none
	 */
	record GraphAnswer(JsonNode body, ReportedUsage usage, GraphError error) {

		boolean refused() {
			return error != null;
		}
	}

	/**
	 * Meta's error object, by its documented codes. Only the codes are kept: Meta's message text can quote the
	 * request back.
	 */
	record GraphError(int status, int code, int subcode) {

		private static final int APPLICATION_REQUEST_LIMIT = 4;
		private static final int UNKNOWN_USER = 110;
		private static final int UNKNOWN_USERNAME_SUBCODE = 2207013;

		static GraphError of(int status, JsonNode body) {
			JsonNode error = body.path("error");
			return new GraphError(status, error.path("code").asInt(0), error.path("error_subcode").asInt(0));
		}

		/** Code 110 with subcode 2207013: no professional account has this username. */
		boolean isUnknownUsername() {
			return code == UNKNOWN_USER && subcode == UNKNOWN_USERNAME_SUBCODE;
		}

		/** Code 4: the app's hourly Rate Limit is used up, for every Handle at once. */
		boolean isApplicationRequestLimit() {
			return code == APPLICATION_REQUEST_LIMIT;
		}

		/** The Rate Limit codes: the app's (4), the user's (17), a Page's (32), a call type's (613), Instagram's. */
		boolean isRateLimit() {
			return code == APPLICATION_REQUEST_LIMIT || code == 17 || code == 32 || code == 613
					|| (code >= 80001 && code <= 80014);
		}

		/** The token is invalid or expired (190, 102), or lacks a permission (10, 200 to 299). */
		boolean isCredentialRefused() {
			return code == 190 || code == 102 || code == 10 || (code >= 200 && code <= 299);
		}

		/** The failure any other refusal is, outside a Rate Limit and an unknown username. */
		PlatformCallFailedException failure() {
			if (isCredentialRefused()) {
				return new SystemCredentialFailedException(DISPLAY_NAME, "Meta refused the System User token ("
						+ InstagramSettings.SYSTEM_USER_TOKEN_VARIABLE + ") with error code " + code);
			}
			return new PlatformCallFailedException(DISPLAY_NAME, new IllegalStateException(
					"Graph API answered " + status + " with error code " + code + ", subcode " + subcode));
		}
	}
}
