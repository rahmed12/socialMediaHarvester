package com.harvester.socialmediaharvester.platform.instagram;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The queries of an Authorized Handle's reads with the owner's Page token: the IG User, its media by date, and one
 * Post's Insights.
 */
final class OwnerReads {

	static final String ACCOUNT = "ig_user";
	static final String MEDIA = "ig_user.media";
	static final String INSIGHTS = "ig_media.insights";

	private static final String ACCOUNT_FIELDS = "id,username,name,followers_count,media_count";
	/** Only the fields the Normalizer reads: response time is what Meta's Rate Limit counts (#17). */
	private static final String MEDIA_FIELDS = "id,caption,media_type,media_product_type,timestamp,permalink,"
			+ "thumbnail_url,media_url,like_count,comments_count";
	/**
	 * Lifetime totals, in this order: Meta answers in the order asked, and the Normalizer's {@code private-metrics}
	 * paths in {@code platforms/instagram.yml} count on it.
	 */
	private static final String INSIGHTS_METRICS = "views,reach,likes,comments,shares,saved";

	private OwnerReads() {
	}

	static Map<String, String> account() {
		return Map.of("fields", ACCOUNT_FIELDS);
	}

	/** One page of media published from {@code windowStart} on, after Meta's {@code after} cursor when given. */
	static Map<String, String> media(Instant windowStart, int pageSize, String afterCursor) {
		Map<String, String> query = new LinkedHashMap<>();
		query.put("fields", MEDIA_FIELDS);
		query.put("since", Long.toString(windowStart.getEpochSecond()));
		query.put("limit", Integer.toString(pageSize));
		if (afterCursor != null) {
			query.put("after", afterCursor);
		}
		return query;
	}

	static Map<String, String> insights() {
		Map<String, String> query = new LinkedHashMap<>();
		query.put("metric", INSIGHTS_METRICS);
		query.put("period", "lifetime");
		return query;
	}
}
