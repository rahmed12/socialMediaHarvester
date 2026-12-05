package com.harvester.socialmediaharvester.platform.instagram;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The {@code fields} expressions of Business Discovery calls. The username sits inside the expression, so only a
 * name Instagram could have (letters, digits, periods and underscores, at most 30) is ever put there.
 */
final class BusinessDiscovery {

	static final String ENDPOINT = "business_discovery";

	private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9._]{1,30}");
	private static final String ACCOUNT_FIELDS = "id,username,name,followers_count,media_count";
	/** Only the fields the Normalizer reads: response time is what Meta's Rate Limit counts (#17). */
	private static final String MEDIA_FIELDS = "id,caption,media_type,media_product_type,timestamp,permalink,"
			+ "thumbnail_url,media_url,like_count,comments_count,view_count";

	private BusinessDiscovery() {
	}

	/** The username in a Handle name such as {@code @nba}, or empty when Instagram could have no such name. */
	static Optional<String> username(String handleName) {
		if (handleName == null) {
			return Optional.empty();
		}
		String name = handleName.trim();
		String username = name.startsWith("@") ? name.substring(1) : name;
		return USERNAME.matcher(username).matches() ? Optional.of(username) : Optional.empty();
	}

	/** The account's id alone, for the Handle lookup. */
	static String accountId(String username) {
		return ENDPOINT + ".username(" + username + "){id}";
	}

	/** The account counts and the newest page of its media. */
	static String firstPage(String username, int pageSize) {
		return ENDPOINT + ".username(" + username + "){" + ACCOUNT_FIELDS + ",media.limit(" + pageSize + "){"
				+ MEDIA_FIELDS + "}}";
	}

	/** The next page of its media, older than the last, after Meta's {@code after} cursor. */
	static String nextPage(String username, int pageSize, String afterCursor) {
		return ENDPOINT + ".username(" + username + "){media.after(" + afterCursor + ").limit(" + pageSize + "){"
				+ MEDIA_FIELDS + "}}";
	}
}
