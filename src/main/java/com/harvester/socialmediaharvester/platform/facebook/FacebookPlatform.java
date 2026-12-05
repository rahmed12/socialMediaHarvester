package com.harvester.socialmediaharvester.platform.facebook;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.client.MetaLogin;
import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.PlatformHarvester;
import com.harvester.socialmediaharvester.client.PlatformLogin;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.exception.AccountNotCollectableException;
import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.DerivedMetricFields;
import com.harvester.socialmediaharvester.model.DerivedPostFields;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.PlatformFlag;
import com.harvester.socialmediaharvester.model.PlatformScheduling;
import com.harvester.socialmediaharvester.model.PostType;
import com.harvester.socialmediaharvester.model.ReportedRateLimit;
import com.harvester.socialmediaharvester.model.Retention;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

/**
 * The Facebook plug-in: Pages read with the System User (a System Credential). Our own Pages are read with the Page
 * token the System User holds for them; other Pages only once Meta approves Page Public Content Access and
 * {@code facebook.public-pages-enabled} is switched on. An Authorized Handle, a Page its owner connected, is read with
 * the owner's Page token, its Posts' Insights as Private Data included. Calls count against Meta's reported Rate
 * Limit, which Instagram shares.
 */
@Component
public class FacebookPlatform implements Platform {

	/** Why a Page we don't own is refused while the public-pages flag is off. */
	static AccountNotCollectableException notOurPage() {
		return new AccountNotCollectableException(FacebookGraphApi.DISPLAY_NAME, "Page",
				FacebookSettings.PUBLIC_PAGES_FLAG, "Meta", "Page Public Content Access");
	}

	private static final String FACEBOOK = "https://www.facebook.com";

	private final FacebookSettings settings;
	private final FacebookGraphApi graphApi;
	private final FacebookHarvester harvester;
	private final PlatformScheduling scheduling;
	private final FacebookRetentionSettings retention;
	private final FacebookLogin login;

	public FacebookPlatform(FacebookSettings settings, FacebookLoginSettings loginSettings,
			WebClient.Builder webClients, Clock clock, FacebookSchedulingSettings scheduling,
			FacebookRetentionSettings retention) {
		this.settings = settings;
		this.scheduling = scheduling.toScheduling();
		this.retention = retention;
		this.graphApi = new FacebookGraphApi(settings, webClients);
		this.harvester = new FacebookHarvester(graphApi, settings.publicPagesEnabled(), clock);
		this.login = new FacebookLogin(new MetaLogin(graphApi.graph(), FacebookGraphApi.DISPLAY_NAME,
				loginSettings.appId(), settings.appSecret(), loginSettings.consentPageUrl(), loginSettings.configId()));
	}

	/** Connect Facebook: Facebook Login for Business, then the Pages the owner manages. */
	@Override
	public Optional<PlatformLogin> login() {
		return Optional.of(login);
	}

	@Override
	public String key() {
		return "facebook";
	}

	@Override
	public String displayName() {
		return FacebookGraphApi.DISPLAY_NAME;
	}

	@Override
	public boolean enabled() {
		return settings.enabled();
	}

	/**
	 * A Page by its username or id, with or without {@code @} or its facebook.com address: one of our own Pages, as
	 * the System User lists them; any other Page only while {@code facebook.public-pages-enabled} is on, else
	 * {@link AccountNotCollectableException}. Empty for a Page Meta doesn't know or a name no Page can have.
	 */
	@Override
	public Mono<String> lookUpAccountId(String handleName, RateLimitCounter rateLimit) {
		return Mono.justOrEmpty(FacebookGraphApi.pageName(handleName))
				.flatMap(name -> ownPage(name, null, rateLimit)
						.switchIfEmpty(Mono.defer(() -> settings.publicPagesEnabled() ? publicPage(name, rateLimit)
								: Mono.error(notOurPage()))));
	}

	/** Our Page with this username or id, looked for a page of our Pages at a time. */
	private Mono<String> ownPage(String name, String afterCursor, RateLimitCounter rateLimit) {
		return graphApi.graph().charged(rateLimit, () -> graphApi.ownPages("id,name,username", afterCursor))
				.flatMap(answer -> {
					if (answer.refused()) {
						return Mono.error(answer.error().failure(FacebookGraphApi.DISPLAY_NAME));
					}
					JsonNode body = answer.body();
					for (JsonNode page : body.path("data")) {
						String id = page.path("id").asString("");
						if (id.equals(name) || page.path("username").asString("").equalsIgnoreCase(name)) {
							return Mono.just(id);
						}
					}
					JsonNode paging = body.path("paging");
					String next = paging.at("/cursors/after").asString("");
					return paging.path("next").isMissingNode() || next.isEmpty() ? Mono.empty()
							: ownPage(name, next, rateLimit);
				});
	}

	private Mono<String> publicPage(String name, RateLimitCounter rateLimit) {
		return graphApi.graph().charged(rateLimit, () -> graphApi.pageByName(name))
				.flatMap(answer -> {
					if (!answer.refused()) {
						return Mono.justOrEmpty(text(answer.body().path("id")));
					}
					return FacebookGraphApi.isUnknownPage(answer.error()) ? Mono.empty()
							: Mono.error(answer.error().failure(FacebookGraphApi.DISPLAY_NAME));
				});
	}

	/** Meta's app-wide hourly usage, read after every call, a Rate Limit Instagram shares. */
	@Override
	public Optional<ReportedRateLimit> reportedRateLimit() {
		return Optional.of(settings.rateLimit());
	}

	@Override
	public List<PlatformFlag> flags() {
		return List.of(new PlatformFlag(FacebookSettings.PUBLIC_PAGES_FLAG,
				"Pages we don't own can be added and collected (Page Public Content Access)",
				settings.publicPagesEnabled()));
	}

	@Override
	public PlatformHarvester harvester() {
		return harvester;
	}

	@Override
	public int defaultTrackingWindowDays() {
		return settings.defaultTrackingWindowDays();
	}

	/** Meta caps neither plain Handles nor Unavailable Posts below the normalized-data cap. */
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
	 * A feed Post's type comes from its {@code status_type}: {@code added_photos} an image, {@code added_video} a
	 * video, {@code shared_story} a link, {@code mobile_status_update} text. An item of the {@code video_reels} edge
	 * (no {@code status_type}, a {@code length}) is a reel, with that length as its duration, its {@code description}
	 * as text and its {@code picture} as thumbnail. Meta gives a Reel's permalink without the host, which is added.
	 */
	@Override
	public DerivedPostFields derivePostFields(JsonNode post) {
		String permalink = permalink(text(post.path("permalink_url")));
		String statusType = text(post.path("status_type"));
		if (isReel(post)) {
			return new DerivedPostFields(PostType.REEL, "reel", permalink, post.path("length").decimalValue(),
					text(post.path("description")), text(post.path("picture")));
		}
		return new DerivedPostFields(postType(statusType), statusType, permalink, null);
	}

	/**
	 * A Reel is a Video, which has no reactions: its likes are its {@code likes} edge's count, likes alone. A Reel
	 * without that count has likes not given. A feed Post's likes come from its YAML path (all its reactions).
	 */
	@Override
	public DerivedMetricFields deriveMetricFields(JsonNode postPayload, DataLabel label) {
		if (label != DataLabel.PUBLIC || !isReel(postPayload)) {
			return DerivedMetricFields.NONE;
		}
		JsonNode likes = postPayload.at("/likes/summary/total_count");
		return likes.isIntegralNumber() ? new DerivedMetricFields(likes.longValue(), null) : DerivedMetricFields.NONE;
	}

	/** An item of the {@code video_reels} edge: no {@code status_type}, a {@code length}. */
	private static boolean isReel(JsonNode post) {
		return text(post.path("status_type")) == null && post.path("length").isNumber();
	}

	private static PostType postType(String statusType) {
		if (statusType == null) {
			return PostType.UNKNOWN;
		}
		return switch (statusType) {
			case "added_photos" -> PostType.IMAGE;
			case "added_video" -> PostType.VIDEO;
			case "shared_story" -> PostType.LINK;
			case "mobile_status_update" -> PostType.TEXT;
			default -> PostType.UNKNOWN;
		};
	}

	private static String permalink(String url) {
		return url != null && url.startsWith("/") ? FACEBOOK + url : url;
	}

	private static String text(JsonNode node) {
		return node.isString() && !node.stringValue().isEmpty() ? node.stringValue() : null;
	}
}
