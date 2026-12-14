package com.harvester.socialmediaharvester.model;

import java.util.regex.Pattern;

/**
 * The rules for a username (GLOSSARY.md): 1 to 30 letters, digits, ".", "-" or "_", so never an "@". Unique in any
 * capitals, which the database's index decides; V24's starting usernames follow the same rules.
 */
public final class Username {

	public static final int MAX_LENGTH = 30;

	/** A regular expression a whole username matches. */
	public static final String PATTERN = "[A-Za-z0-9._-]{1," + MAX_LENGTH + "}";

	public static final String RULES = "1 to " + MAX_LENGTH + " letters, digits, \".\", \"-\" or \"_\"";

	private static final Pattern COMPILED = Pattern.compile(PATTERN);

	private Username() {
	}

	public static boolean isValid(String username) {
		return username != null && COMPILED.matcher(username).matches();
	}
}
