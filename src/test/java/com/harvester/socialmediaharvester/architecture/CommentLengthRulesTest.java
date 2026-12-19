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
	void threeConsecutiveHashCommentLinesAreOverTheLimit() {
		List<String> sample = List.of(
				"# One.",
				"# Two.",
				"key: value # trailing, not part of a run",
				"  # One.",
				"  # Two.",
				"  # Three.",
				"other: value");

		assertThat(CommentLengthRules.hashViolations("a.yml", sample)).containsExactly(
				"a.yml:4: 3 consecutive # comment lines, limit 2; " + ADVICE);
	}

	@Test
	void aBlankLineEndsARun() {
		List<String> sample = List.of("// One.", "// Two.", "", "// Three.");

		assertThat(CommentLengthRules.javaViolations("A.java", sample)).isEmpty();
		assertThat(CommentLengthRules.hashViolations("a.yml", List.of("# One.", "# Two.", "", "# Three.")))
				.isEmpty();
	}

	@Test
	void typeScriptCountsLineAndBlockCommentsButNotTemplateLiterals() {
		List<String> sample = List.of(
				"const css = `",
				"// one",
				"// two",
				"// three",
				"`",
				"/* One.",
				" * Two.",
				" * Three. */",
				"// One.",
				"// Two.",
				"// Three.");

		assertThat(CommentLengthRules.typeScriptViolations("a.ts", sample)).containsExactly(
				"a.ts:6: comment has 3 description lines, limit 2; " + ADVICE,
				"a.ts:9: 3 consecutive // comment lines, limit 2; " + ADVICE);
	}

	@Test
	void aShebangIsNotPartOfAHashCommentRun() {
		List<String> sample = List.of("#!/usr/bin/env bash", "# One.", "# Two.", "set -e");

		assertThat(CommentLengthRules.hashViolations("script", sample)).isEmpty();
	}

	@Test
	void thePathDecidesTheCommentSyntaxAndWhetherTheFileIsChecked() {
		List<String> hashRun = List.of("# One.", "# Two.", "# Three.");
		List<String> slashRun = List.of("// One.", "// Two.", "// Three.");

		assertThat(CommentLengthRules.violations("src/main/resources/application.yml", hashRun)).hasSize(1);
		assertThat(CommentLengthRules.violations("scripts/git-hooks/pre-commit", hashRun)).hasSize(1);
		assertThat(CommentLengthRules.violations("src/main/java/A.java", slashRun)).hasSize(1);
		assertThat(CommentLengthRules.violations("frontend/src/ui/A.tsx", slashRun)).hasSize(1);
		assertThat(CommentLengthRules.violations("frontend/vite.config.js", slashRun)).hasSize(1);
		assertThat(CommentLengthRules.violations("scripts/wizards/meta-setup.sh", hashRun)).isEmpty();
		assertThat(CommentLengthRules.violations("frontend/node_modules/x/index.ts", slashRun)).isEmpty();
		assertThat(CommentLengthRules.violations("docs/notes.yml", hashRun)).isEmpty();
	}

	@Test
	void ciAndTheActionsAreCheckedButTheAgentWorkflowsAreNot() {
		List<String> hashRun = List.of("# One.", "# Two.", "# Three.");

		assertThat(CommentLengthRules.violations(".github/workflows/ci.yml", hashRun)).hasSize(1);
		assertThat(CommentLengthRules.violations(".github/actions/prepare-build/action.yml", hashRun)).hasSize(1);
		assertThat(CommentLengthRules.violations(".github/actions/agent-database/start-database", hashRun))
				.hasSize(1);
		assertThat(CommentLengthRules.violations(".github/workflows/agent-implement-spec.yml", hashRun)).isEmpty();
	}

	@Test
	void threeConsecutiveSqlLineCommentsAreOverTheLimit() {
		List<String> sample = List.of(
				"-- One.",
				"-- Two.",
				"select 1; -- trailing, not part of a run",
				"  -- One.",
				"  -- Two.",
				"  -- Three.",
				"select 2;");

		assertThat(CommentLengthRules.sqlViolations("a.sql", sample)).containsExactly(
				"a.sql:4: 3 consecutive -- comment lines, limit 2; " + ADVICE);
	}

	@Test
	void seedsAndMigrationsAfterV25AreCheckedButAppliedMigrationsAreNot() {
		List<String> dashRun = List.of("-- One.", "-- Two.", "-- Three.");
		String migrations = "src/main/resources/db/migration/";

		assertThat(CommentLengthRules.violations("src/main/resources/db/seed/R__seed.sql", dashRun)).hasSize(1);
		assertThat(CommentLengthRules.violations(migrations + "V26__a.sql", dashRun)).hasSize(1);
		assertThat(CommentLengthRules.violations(migrations + "V30__a.sql", dashRun)).hasSize(1);
		assertThat(CommentLengthRules.violations(migrations + "V100__a.sql", dashRun)).hasSize(1);
		assertThat(CommentLengthRules.violations(migrations + "V25__a.sql", dashRun)).isEmpty();
		assertThat(CommentLengthRules.violations(migrations + "V3__a.sql", dashRun)).isEmpty();
	}
}
