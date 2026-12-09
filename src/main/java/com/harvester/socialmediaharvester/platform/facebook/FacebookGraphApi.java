package com.harvester.socialmediaharvester.platform.facebook;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.client.MetaGraphApi;
import com.harvester.socialmediaharvester.client.MetaGraphApi.Answer;
import com.harvester.socialmediaharvester.client.MetaGraphApi.Error;
import com.harvester.socialmediaharvester.exception.SystemCredentialFailedException;
import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Mono;

/**
 * Facebook's Graph API calls, made by the shared {@link MetaGraphApi}, and the {@code fields} each one asks for. Our
 * own Pages, with their Page tokens, are listed with the System User token; a Page is read with whichever token it
 * is given.
 */
class FacebookGraphApi {

	static final String DISPLAY_NAME = "Facebook";

	static final String OWN_PAGES = "me/accounts";
	static final String PAGE = "page";
	static final String FEED = "feed";
	static final String REELS = "video_reels";
	static final String INSIGHTS = "post.insights";

	/** The Page's counts; {@code fan_count} is its likes, {@code followers_count} its followers. */
	static final String PAGE_FIELDS = "id,name,username,link,followers_count,fan_count";

	/**
	 * The total of all reactions, the one the Normalizer reads as likes, and each type's own count, kept in the Raw
	 * Payload. Each type must be one Meta accepts ({@code SAD}, not {@code SORRY}); any other fails the whole call.
	 */
	private static final String REACTIONS = "reactions.summary(total_count).limit(0),"
			+ reactionType("LIKE") + "," + reactionType("LOVE") + "," + reactionType("WOW") + ","
			+ reactionType("HAHA") + "," + reactionType("SAD") + "," + reactionType("ANGRY") + ","
			+ reactionType("CARE");
	private static final String COMMENTS = "comments.summary(true).limit(0)";
	/** A Video's likes edge, its only like count: likes alone, not the other reactions. */
	private static final String LIKES = "likes.summary(total_count).limit(0)";

	/** {@code shares} is left out of the answer when no one shared the Post. */
	static final String FEED_FIELDS = "id,message,created_time,permalink_url,full_picture,status_type,shares,"
			+ COMMENTS + "," + REACTIONS;
	/**
	 * A Reel is a Video, which has no {@code reactions}: asking for them makes Meta refuse the whole call. Its likes
	 * come from {@code likes} instead. {@code post_id} is the Reel's Page Post, whose Insights an Authorized Handle
	 * reads.
	 */
	static final String REELS_FIELDS = "id,description,created_time,permalink_url,length,picture,post_id," + COMMENTS
			+ "," + LIKES;

	/**
	 * A Post's lifetime Insights; the Normalizer's {@code private-metrics} paths in {@code platforms/facebook.yml}
	 * pick each one by its name. {@code post_media_view} (views)
	 * and {@code post_total_media_view_unique} (reach) replaced the impressions metrics in 2025.
	 */
	static final String INSIGHTS_METRICS = "post_media_view,post_total_media_view_unique";

	/** A Page username (letters, digits, periods, hyphens) or a numeric Page id; nothing else reaches the URL. */
	private static final Pattern PAGE_NAME = Pattern.compile("[A-Za-z0-9.\\-]{1,100}");
	private static final Pattern PAGE_URL = Pattern.compile("^(https?://)?(www\\.|m\\.)?facebook\\.com/",
			Pattern.CASE_INSENSITIVE);

	private static final int ALIAS_NOT_FOUND = 803;
	private static final int INVALID_PARAMETER = 100;
	private static final int OBJECT_NOT_FOUND_SUBCODE = 33;

	private final FacebookSettings settings;
	private final MetaGraphApi graph;

	FacebookGraphApi(FacebookSettings settings, WebClient.Builder webClients) {
		this.settings = settings;
		this.graph = new MetaGraphApi(DISPLAY_NAME, settings.baseUrl(), settings.apiVersion(), settings.appSecret(),
				settings.calls(), webClients);
	}

	String version() {
		return graph.version();
	}

	MetaGraphApi graph() {
		return graph;
	}

	/** The System User token, for a Page we don't own; fails when it isn't set. */
	Mono<Secret> systemUserToken() {
		return settings.hasSystemCredential() ? Mono.just(settings.systemUserToken())
				: Mono.error(new SystemCredentialFailedException(DISPLAY_NAME,
						"set " + MetaGraphApi.SYSTEM_USER_TOKEN_VARIABLE));
	}

	/** One page of the Pages the System User was given, with these fields, after Meta's cursor if any. */
	Mono<Answer> ownPages(String fields, String afterCursor) {
		Map<String, String> query = new LinkedHashMap<>();
		query.put("fields", fields);
		query.put("limit", "100");
		if (afterCursor != null) {
			query.put("after", afterCursor);
		}
		return systemUserToken().flatMap(token -> graph.get(OWN_PAGES, query, token));
	}

	/**
	 * A Page found by its username or id, with the System User token: possible only with Page Public Content Access.
	 */
	Mono<Answer> pageByName(String name) {
		return systemUserToken().flatMap(token -> graph.get(name, Map.of("fields", "id"), token));
	}

	/** The Page's counts, read with {@code token}. */
	Mono<Answer> page(String pageId, Secret token) {
		return graph.get(pageId, Map.of("fields", PAGE_FIELDS), token);
	}

	/** One page of the Page's feed published from {@code sinceEpochSecond} on, newest first. */
	Mono<Answer> feed(String pageId, long sinceEpochSecond, String afterCursor, Secret token) {
		Map<String, String> query = edgeQuery(FEED_FIELDS, afterCursor);
		query.put("since", Long.toString(sinceEpochSecond));
		return graph.get(pageId + "/" + FEED, query, token);
	}

	/** One page of the Page's Reels, newest first. */
	Mono<Answer> reels(String pageId, String afterCursor, Secret token) {
		return graph.get(pageId + "/" + REELS, edgeQuery(REELS_FIELDS, afterCursor), token);
	}

	/** One Page Post's lifetime Insights, read with the owner's Page token. */
	Mono<Answer> insights(String pagePostId, Secret token) {
		Map<String, String> query = new LinkedHashMap<>();
		query.put("metric", INSIGHTS_METRICS);
		query.put("period", "lifetime");
		return graph.get(pagePostId + "/insights", query, token);
	}

	private Map<String, String> edgeQuery(String fields, String afterCursor) {
		Map<String, String> query = new LinkedHashMap<>();
		query.put("fields", fields);
		query.put("limit", Integer.toString(settings.pageSize()));
		if (afterCursor != null) {
			query.put("after", afterCursor);
		}
		return query;
	}

	/**
	 * The Page username or id in a Handle name such as {@code @harvestertestpage} or
	 * {@code https://www.facebook.com/harvestertestpage}, or empty when no Page could have it.
	 */
	static Optional<String> pageName(String handleName) {
		if (handleName == null) {
			return Optional.empty();
		}
		String name = PAGE_URL.matcher(handleName.trim()).replaceFirst("");
		if (name.startsWith("@")) {
			name = name.substring(1);
		}
		if (name.endsWith("/")) {
			name = name.substring(0, name.length() - 1);
		}
		return PAGE_NAME.matcher(name).matches() ? Optional.of(name) : Optional.empty();
	}

	/** Meta knows no Page by this name or id: an unknown alias (803), or a missing object (100, subcode 33). */
	static boolean isUnknownPage(Error error) {
		return error.code() == ALIAS_NOT_FOUND
				|| (error.code() == INVALID_PARAMETER && error.subcode() == OBJECT_NOT_FOUND_SUBCODE);
	}

	private static String reactionType(String type) {
		return "reactions.type(" + type + ").summary(total_count).limit(0).as(reactions_"
				+ type.toLowerCase(Locale.ROOT) + ")";
	}
}
