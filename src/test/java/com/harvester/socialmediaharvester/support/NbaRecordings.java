package com.harvester.socialmediaharvester.support;

import java.util.function.UnaryOperator;

/** The NBA Handle the YouTube recordings answer with, and the ids of its three videos. */
public final class NbaRecordings {

	public static final String NBA_ACCOUNT_ID = "UCWJ2lWNubArHWmf3FIHbfcQ";
	public static final String TOP_PLAYS = "Xq8VlTnD2aA";
	public static final String POSTGAME_SHOW = "Lw3pQmZ7cFo";
	public static final String BUZZER_BEATERS = "Rt5nYb0kJeU";

	private static final String ANOTHER_ACCOUNT_ID = "UCO9a_ryN_l7DIDS-VIt-zmw";

	private NbaRecordings() {
	}

	/** The NBA recordings as another Handle's, whose videos' ids end in this suffix. */
	public static UnaryOperator<String> asAnotherHandle(String videoIdSuffix) {
		return recording -> recording.replace(NBA_ACCOUNT_ID, ANOTHER_ACCOUNT_ID)
				.replace(TOP_PLAYS, TOP_PLAYS + videoIdSuffix)
				.replace(POSTGAME_SHOW, POSTGAME_SHOW + videoIdSuffix)
				.replace(BUZZER_BEATERS, BUZZER_BEATERS + videoIdSuffix);
	}
}
