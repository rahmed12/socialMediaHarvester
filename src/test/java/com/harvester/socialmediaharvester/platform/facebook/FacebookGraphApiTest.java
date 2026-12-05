package com.harvester.socialmediaharvester.platform.facebook;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The {@code fields} Facebook asks for: Meta refuses the whole call (error 100) when one reaction type isn't in its
 * list, or when one field doesn't exist on the node, so a wrong one must fail here, not in a live Collection Run.
 */
class FacebookGraphApiTest {

	/** The types Meta's error 100 names as allowed for {@code reactions.type(...)}. */
	private static final Set<String> META_REACTION_TYPES = Set.of("NONE", "LIKE", "LOVE", "WOW", "HAHA", "SAD",
			"ANGRY", "THANKFUL", "PRIDE", "CARE", "FIRE", "HUNDRED");

	/**
	 * The fields and edges a Video (a Reel) has in the Graph API reference that this harvester asks for. A Video has
	 * no {@code reactions}: Meta answers "(#100) Tried accessing nonexisting field (reactions)".
	 */
	private static final Set<String> VIDEO_FIELDS = Set.of("id", "description", "created_time", "permalink_url",
			"length", "picture", "post_id", "comments", "likes");

	private static final Pattern REACTION_TYPE = Pattern.compile("reactions\\.type\\(([^)]*)\\)");

	@Test
	void everyReactionTypeAskedForIsOneMetaAccepts() {
		assertThat(reactionTypes(FacebookGraphApi.FEED_FIELDS)).isNotEmpty().allMatch(META_REACTION_TYPES::contains);
	}

	@Test
	void eachReactionShownOnAFeedPostIsCountedOnItsOwn() {
		String fields = FacebookGraphApi.FEED_FIELDS;
		assertThat(reactionTypes(fields)).containsExactlyInAnyOrder("LIKE", "LOVE", "WOW", "HAHA", "SAD", "ANGRY",
				"CARE");
		assertThat(fields).contains("reactions.summary(total_count).limit(0)")
				.contains("reactions.type(SAD).summary(total_count).limit(0).as(reactions_sad)")
				.contains("reactions.type(CARE).summary(total_count).limit(0).as(reactions_care)");
	}

	@Test
	void reelsAskOnlyForFieldsAVideoHas() {
		assertThat(fieldNames(FacebookGraphApi.REELS_FIELDS)).doesNotContain("reactions")
				.allMatch(VIDEO_FIELDS::contains);
	}

	@Test
	void reelsCountTheirLikesAndComments() {
		assertThat(FacebookGraphApi.REELS_FIELDS).contains("likes.summary(total_count).limit(0)")
				.contains("comments.summary(true).limit(0)");
	}

	/** Each requested field's or edge's name, without its modifiers: {@code likes.summary(...)} is {@code likes}. */
	private static List<String> fieldNames(String fields) {
		return Arrays.stream(fields.split(",")).map(field -> field.split("\\.", 2)[0]).toList();
	}

	private static List<String> reactionTypes(String fields) {
		return REACTION_TYPE.matcher(fields).results().map(result -> result.group(1)).toList();
	}
}
