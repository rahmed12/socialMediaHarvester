package com.harvester.socialmediaharvester.platform.instagram;

import java.time.Clock;
import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.PlatformHarvester;
import com.harvester.socialmediaharvester.model.DerivedPostFields;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.PlatformScheduling;
import com.harvester.socialmediaharvester.model.PostType;
import com.harvester.socialmediaharvester.model.ReportedRateLimit;
import com.harvester.socialmediaharvester.model.Retention;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

/**
 * The Instagram plug-in: Public Data read through Business Discovery on our own professional account with the
 * System User token (a System Credential). Meta reports its app-wide hourly Rate Limit after every call.
 */
@Component
public class InstagramPlatform implements Platform {

	private final InstagramSettings settings;
	private final InstagramGraphApi graphApi;
	private final InstagramHarvester harvester;
	private final PlatformScheduling scheduling;
	private final InstagramRetentionSettings retention;

	public InstagramPlatform(InstagramSettings settings, WebClient.Builder webClients, Clock clock,
			InstagramSchedulingSettings scheduling, InstagramRetentionSettings retention) {
		this.settings = settings;
		this.retention = retention;
		this.scheduling = scheduling.toScheduling();
		this.graphApi = new InstagramGraphApi(settings, webClients);
		this.harvester = new InstagramHarvester(graphApi, settings.mediaPageSize(), clock);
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
	 * Business Discovery by username, with or without its {@code @}: the account's Instagram id, or empty for an
	 * unknown username (error 110, subcode 2207013) or a name Instagram can't have. A refused System Credential fails
	 * with {@code SystemCredentialFailedException}, any other refusal with {@code PlatformCallFailedException}.
	 */
	@Override
	public Mono<String> lookUpAccountId(String handleName) {
		return Mono.justOrEmpty(BusinessDiscovery.username(handleName))
				.flatMap(username -> graphApi.discover(BusinessDiscovery.accountId(username)))
				.flatMap(answer -> {
					if (!answer.refused()) {
						return Mono.justOrEmpty(text(answer.body().at("/business_discovery/id")));
					}
					return InstagramGraphApi.isUnknownUsername(answer.error()) ? Mono.empty()
							: Mono.error(answer.error().failure(InstagramGraphApi.DISPLAY_NAME));
				});
	}

	/** Meta's app-wide hourly usage, read from {@code X-App-Usage} after every call. */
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
	 * {@code CAROUSEL_ALBUM} is a carousel, {@code IMAGE} an image, a {@code VIDEO} shown as {@code REELS} a reel
	 * and any other {@code VIDEO} a video. The native label keeps both of Meta's fields, such as
	 * {@code VIDEO/REELS}. Business Discovery gives no duration.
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
