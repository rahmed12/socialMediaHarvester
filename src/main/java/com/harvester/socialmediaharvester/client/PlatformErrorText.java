package com.harvester.socialmediaharvester.client;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A Platform's own words about an error, made safe to put in an exception message and the log. A Platform's error
 * message can quote the request back, so one that names a credential or holds anything that looks like a token is
 * left out whole rather than trimmed.
 */
public final class PlatformErrorText {

	/** What {@link #message(String)} gives instead of a message it leaves out. */
	public static final String WITHHELD = "(message withheld: it may hold a credential)";

	private static final int MAX_MESSAGE_LENGTH = 300;

	private static final List<String> CREDENTIAL_NAMES = List.of("access_token", "appsecret_proof", "client_secret",
			"refresh_token", "api_key", "key=", "bearer ");

	/**
	 * A token's shape: Meta's start with {@code EAA}, Google's access tokens with {@code ya29.} and its API keys
	 * with {@code AIza}; any other unbroken run of 32 token characters (a hex proof, a JWT part) counts too.
	 */
	private static final Pattern TOKEN_LIKE = Pattern
		.compile("EAA[A-Za-z0-9]{10,}|ya29\\.|AIza[0-9A-Za-z_-]{10,}|[A-Za-z0-9_\\-.~+/=]{32,}");

	private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z0-9_.\\-]{1,64}");

	private PlatformErrorText() {
	}

	/**
	 * The Platform's error message on one line, or {@link #WITHHELD} when it names a credential or holds anything
	 * that looks like a token; {@code ""} when there is none.
	 */
	public static String message(String message) {
		if (message == null || message.isBlank()) {
			return "";
		}
		String lower = message.toLowerCase(Locale.ROOT);
		if (CREDENTIAL_NAMES.stream().anyMatch(lower::contains) || TOKEN_LIKE.matcher(message).find()) {
			return WITHHELD;
		}
		String oneLine = message.replaceAll("\\p{Cntrl}+", " ").strip();
		return oneLine.length() <= MAX_MESSAGE_LENGTH ? oneLine : oneLine.substring(0, MAX_MESSAGE_LENGTH) + "...";
	}

	/** A short name the Platform gives (an error type, a reason, a trace id) when it is one, else {@code ""}. */
	public static String identifier(String value) {
		return value != null && IDENTIFIER.matcher(value).matches() ? value : "";
	}
}
