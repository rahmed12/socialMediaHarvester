package com.harvester.socialmediaharvester.platform.instagram;

import java.time.Clock;
import java.util.Optional;

import org.springframework.stereotype.Component;

import com.harvester.socialmediaharvester.client.MetaOAuth;
import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.PlatformHarvester;
import com.harvester.socialmediaharvester.client.PlatformLogin;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.model.DerivedPostFields;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.PlatformScheduling;
import com.harvester.socialmediaharvester.model.PostType;
import com.harvester.socialmediaharvester.model.ReportedRateLimit;
import com.harvester.socialmediaharvester.model.Retention;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

/**
 * The Instagram plug-in: Public Data through Business Discovery on our professional account and the System User.
 * An Authorized Handle is read with its owner's Page token, Insights as Private Data included.
 */
@Component
public class InstagramPlatform implements Platform {

	private final InstagramSettings settings;
	private final InstagramGraphApi graphApi;
	private final InstagramHarvester harvester;
	private final PlatformScheduling scheduling;
	private final InstagramRetentionSettings retention;
	private final InstagramLogin platformLogin;

	public InstagramPlatform(InstagramSettings settings, InstagramLoginSettings platformLoginSettings,
			InstagramWebClient webClient, Clock clock, InstagramSchedulingSettings scheduling,
			InstagramRetentionSettings retention) {
		this.settings = settings;
		this.retention = retention;
		this.scheduling = scheduling.toScheduling();
		this.graphApi = new InstagramGraphApi(settings, webClient);
		this.harvester = new InstagramHarvester(graphApi, settings.mediaPageSize(), clock);
		this.platformLogin = new InstagramLogin(new MetaOAuth(graphApi.graph(), InstagramGraphApi.DISPLAY_NAME,
				platformLoginSettings.appId(), settings.appSecret(), platformLoginSettings.consentPageUrl(),
				platformLoginSettings.configId()));
	}

	@Override
	public String key() {
		return "instagram";
	}

	@Override
	public String displayName() {
		return InstagramGraphApi.DISPLAY_NAME;
	}

	@Override
	public boolean enabled() {
		return settings.enabled();
	}

	/**
	 * The Instagram id Business Discovery finds for a username, with or without its {@code @}, or empty if none.
	 * A refused System Credential fails with {@code SystemCredentialFailedException}.
	 */
	@Override
	public Mono<String> lookUpAccountId(String handleName, RateLimitCounter rateLimit) {
		InstagramGraphApi.SystemUserTokens tokens = graphApi.systemUserTokens();
		return Mono.justOrEmpty(BusinessDiscovery.username(handleName))
				.flatMap(username -> graphApi.discoveryAccountId(tokens,
								call -> graphApi.graph().charged(rateLimit, () -> call))
						.flatMap(discoveryAccountId -> lookUp(discoveryAccountId, username, tokens, rateLimit)));
	}

	private Mono<String> lookUp(String discoveryAccountId, String username, InstagramGraphApi.SystemUserTokens tokens,
			RateLimitCounter rateLimit) {
		return graphApi.graph().charged(rateLimit, () -> graphApi.discover(discoveryAccountId,
						BusinessDiscovery.accountId(username), tokens))
				.flatMap(answer -> {
					if (tokens.fallBackFrom(answer)) {
						return lookUp(discoveryAccountId, username, tokens, rateLimit);
					}
					if (!answer.refused()) {
						return Mono.justOrEmpty(text(answer.body().at("/business_discovery/id")));
					}
					return InstagramGraphApi.isUnknownUsername(answer.error()) ? Mono.empty()
							: Mono.error(answer.error().failure(InstagramGraphApi.DISPLAY_NAME,
									InstagramSettings.SYSTEM_USER_TOKEN_VARIABLES));
				});
	}

	/** Connect Instagram: Facebook Login for Business, then the owner's Instagram accounts linked to their Pages. */
	@Override
	public Optional<PlatformLogin> platformLogin() {
		return Optional.of(platformLogin);
	}

	/** Instagram's own Rate Limit (ADR 0022): Meta's app usage, read from {@code X-App-Usage} after each call. */
	@Override
	public Optional<ReportedRateLimit> reportedRateLimit() {
		return Optional.of(settings.rateLimit());
	}

	@Override
	public PlatformHarvester harvester() {
		return harvester;
	}

	@Override
	public int defaultTrackingWindowDays() {
		return settings.defaultTrackingWindowDays();
	}

	/** No plain-Handle cap, and Unavailable Posts stay until the normalized-data cap (ADR 0009). */
	@Override
	public Retention retention() {
		return new Retention(retention.rawPayloadDays(), retention.normalizedDataDays(), null, false,
				retention.expiredRevokedDays());
	}

	@Override
	public PlatformScheduling scheduling() {
		return scheduling;
	}

	@Override
	public NormalizerMapping normalizerMapping() {
		return settings.normalizer();
	}

	/**
	 * A {@code VIDEO} shown as {@code REELS} is a reel; the native label keeps both, such as {@code VIDEO/REELS}.
	 * Business Discovery gives no duration.
	 */
	@Override
	public DerivedPostFields derivePostFields(JsonNode media) {
		String mediaType = text(media.path("media_type"));
		String productType = text(media.path("media_product_type"));
		return new DerivedPostFields(postType(mediaType, productType), nativeType(mediaType, productType),
				text(media.path("permalink")), null);
	}

	private static PostType postType(String mediaType, String productType) {
		if (mediaType == null) {
			return PostType.UNKNOWN;
		}
		return switch (mediaType) {
			case "CAROUSEL_ALBUM" -> PostType.CAROUSEL;
			case "IMAGE" -> PostType.IMAGE;
			case "VIDEO" -> "REELS".equals(productType) ? PostType.REEL : PostType.VIDEO;
			default -> PostType.UNKNOWN;
		};
	}

	private static String nativeType(String mediaType, String productType) {
		if (mediaType == null || productType == null) {
			return mediaType == null ? productType : mediaType;
		}
		return mediaType + "/" + productType;
	}

	private static String text(JsonNode node) {
		return node.isString() && !node.stringValue().isEmpty() ? node.stringValue() : null;
	}
}
