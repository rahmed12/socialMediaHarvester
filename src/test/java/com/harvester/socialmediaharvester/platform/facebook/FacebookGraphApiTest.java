package com.harvester.socialmediaharvester.platform.facebook;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The reaction types Facebook asks for: Meta refuses the whole call (error 100) when one isn't in its list, so a
 * wrong one must fail here, not in a live Collection Run.
 */
class FacebookGraphApiTest {

	/** The types Meta's error 100 names as allowed for {@code reactions.type(...)}. */
	private static final Set<String> META_REACTION_TYPES = Set.of("NONE", "LIKE", "LOVE", "WOW", "HAHA", "SAD",
			"ANGRY", "THANKFUL", "PRIDE", "CARE", "FIRE", "HUNDRED");

	private static final Pattern REACTION_TYPE = Pattern.compile("reactions\\.type\\(([^)]*)\\)");

	@ParameterizedTest
	@MethodSource("fieldsAskedFor")
	void everyReactionTypeAskedForIsOneMetaAccepts(String fields) {
		assertThat(reactionTypes(fields)).isNotEmpty().allMatch(META_REACTION_TYPES::contains);
	}

	@ParameterizedTest
	@MethodSource("fieldsAskedFor")
	void eachReactionShownOnAPostIsCountedOnItsOwn(String fields) {
		assertThat(reactionTypes(fields)).containsExactlyInAnyOrder("LIKE", "LOVE", "WOW", "HAHA", "SAD", "ANGRY",
				"CARE");
		assertThat(fields).contains("reactions.type(SAD).summary(total_count).limit(0).as(reactions_sad)")
				.contains("reactions.type(CARE).summary(total_count).limit(0).as(reactions_care)");
	}

	/** The {@code fields} of each call that asks for reactions. */
	static List<String> fieldsAskedFor() {
		return List.of(FacebookGraphApi.FEED_FIELDS, FacebookGraphApi.REELS_FIELDS);
	}

	private static List<String> reactionTypes(String fields) {
		return REACTION_TYPE.matcher(fields).results().map(result -> result.group(1)).toList();
	}
}
