package com.harvester.socialmediaharvester.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** Each comment limit goes red on a sample just over it and stays green at it. */
class CommentLengthRulesTest {

	private static final String ADVICE = "say the why in a line or two, or point to an ADR in docs/adr/";

	@Test
	void aJavadocWithThreeDescriptionLinesIsOverTheLimit() {
		List<String> sample = List.of(
				"class A {",
				"\t/**",
				"\t * One.",
				"\t *",
				"\t * Two.",
				"\t * Three.",
				"\t * @param x the x, said in one line",
				"\t */",
				"\tvoid a(int x) {}",
				"}");

		assertThat(CommentLengthRules.javaViolations("A.java", sample)).containsExactly(
				"A.java:2: comment has 3 description lines, limit 2; " + ADVICE);
	}

	@Test
	void aBlockCommentCountsTheTextOnItsOpeningAndClosingLines() {
		List<String> sample = List.of("/* One.", " * Two.", " * Three. */");

		assertThat(CommentLengthRules.javaViolations("A.java", sample)).containsExactly(
				"A.java:1: comment has 3 description lines, limit 2; " + ADVICE);
	}

	@Test
	void twoDescriptionLinesAndOneLineTagsAreWithinTheLimit() {
		List<String> sample = List.of(
				"/**",
				" * One.",
				" * Two.",
				" *",
				" * @param x the x",
				" * @return the y",
				" */",
				"/** One line. */");

		assertThat(CommentLengthRules.javaViolations("A.java", sample)).isEmpty();
	}

	@Test
	void aBlockTagRunningPastOneLineIsOverTheLimit() {
		List<String> sample = List.of(
				"/**",
				" * One.",
				" * @throws IllegalStateException when the thing",
				" *         is not there",
				" */");

		assertThat(CommentLengthRules.javaViolations("A.java", sample)).containsExactly(
				"A.java:3: block tag @throws runs past one line; " + ADVICE);
	}

	@Test
	void threeConsecutiveLineCommentsAreOverTheLimit() {
		List<String> sample = List.of(
				"\t// One.",
				"\t// Two.",
				"\tint x = 1; // a trailing comment is not part of the run",
				"\t// One.",
				"\t// Two.",
				"\t// Three.",
				"\tint y = 2;");

		assertThat(CommentLengthRules.javaViolations("A.java", sample)).containsExactly(
				"A.java:4: 3 consecutive // comment lines, limit 2; " + ADVICE);
	}

	@Test
	void commentLikeLinesInsideATextBlockAreNotComments() {
		List<String> sample = List.of(
				"String sql = \"\"\"",
				"\t// one",
				"\t// two",
				"\t// three",
				"\t/* four",
				"\t\"\"\";");

		assertThat(CommentLengthRules.javaViolations("A.java", sample)).isEmpty();
	}

	@Test
	void threeConsecutiveYamlCommentLinesAreOverTheLimit() {
		List<String> sample = List.of(
				"# One.",
				"# Two.",
				"key: value # trailing, not part of a run",
				"  # One.",
				"  # Two.",
				"  # Three.",
				"other: value");

		assertThat(CommentLengthRules.yamlViolations("a.yml", sample)).containsExactly(
				"a.yml:4: 3 consecutive # comment lines, limit 2; " + ADVICE);
	}

	@Test
	void aBlankLineEndsARun() {
		List<String> sample = List.of("// One.", "// Two.", "", "// Three.");

		assertThat(CommentLengthRules.javaViolations("A.java", sample)).isEmpty();
		assertThat(CommentLengthRules.yamlViolations("a.yml", List.of("# One.", "# Two.", "", "# Three.")))
				.isEmpty();
	}
}
