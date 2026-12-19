package com.harvester.socialmediaharvester.architecture;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * CODING_STANDARDS.md's comment limit, read from source: a comment or Javadoc keeps to 2 description lines,
 * a block tag to one line, and a run of {@code //}, {@code #} or {@code --} lines to 2.
 */
public final class CommentLengthRules {

	static final int MAX_LINES = 2;
	private static final String ADVICE = "say the why in a line or two, or point to an ADR in docs/adr/";
	private static final Pattern BLOCK_TAG = Pattern.compile("^@(\\w+)");
	private static final String TEXT_BLOCK_QUOTES = "\"\"\"";
	private static final String TEMPLATE_QUOTE = "`";
	private static final List<String> WALKED_ROOTS = List.of("src/main", "src/test", "scripts",
			"frontend/src", ".github");
	private static final List<Language> LANGUAGES = List.of(
			new Language("src/(main|test)/java/.*\\.java", CommentLengthRules::javaViolations),
			new Language("src/(main|test)/resources/.*\\.ya?ml", CommentLengthRules::hashViolations),
			// scripts/wizards/ holds the /wizard skill's generated library, which stays identical to the skill's.
			new Language("scripts/(?!wizards/)(.*/)?([^/.]+|[^/]+\\.(sh|py))", CommentLengthRules::hashViolations),
			new Language("frontend/(src/.*\\.tsx?|[^/]+\\.(ts|js|mjs|cjs))",
					CommentLengthRules::typeScriptViolations),
			// The agent-*.yml workflows keep their long header comments: CODING_STANDARDS.md, Comments.
			new Language("\\.github/(workflows/ci\\.yml|actions/.*/(action\\.ya?ml|[^/.]+|[^/]+\\.(sh|py)))",
					CommentLengthRules::hashViolations),
			new Language("src/main/resources/db/seed/[^/]+\\.sql", CommentLengthRules::sqlViolations),
			// V1 to V25 are applied and Flyway checksums them, comments included, so they stay as they are.
			new Language("src/main/resources/db/migration/V(2[6-9]|[3-9][0-9]|[1-9][0-9]{2,})__[^/]*\\.sql",
					CommentLengthRules::sqlViolations));

	private CommentLengthRules() {
	}

	/** The pre-commit hook runs this on its staged files: {@code java CommentLengthRules.java <path>...}. */
	public static void main(String... paths) throws IOException {
		List<String> violations = new ArrayList<>();
		for (String path : paths) {
			if (Files.isRegularFile(Path.of(path))) {
				violations.addAll(violations(path, Files.readAllLines(Path.of(path))));
			}
		}
		violations.forEach(System.out::println);
		System.exit(violations.isEmpty() ? 0 : 1);
	}

	/** Every over-limit comment in the files the rule covers, under the repository root {@code root}. */
	public static List<String> violationsUnder(Path root) {
		List<String> violations = new ArrayList<>();
		List<Stream<Path>> trees = new ArrayList<>();
		try {
			for (String walked : WALKED_ROOTS) {
				trees.add(Files.walk(root.resolve(walked)));
			}
			trees.add(Files.list(root.resolve("frontend")));
			for (Path file : trees.stream().flatMap(tree -> tree).filter(Files::isRegularFile).sorted().toList()) {
				violations.addAll(violations(root.relativize(file).toString(), Files.readAllLines(file)));
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		} finally {
			trees.forEach(Stream::close);
		}
		return violations;
	}

	/** The violations in one file, by the comment syntax its repository-relative path implies; none if out of scope. */
	public static List<String> violations(String path, List<String> lines) {
		String normalized = path.replace('\\', '/').replaceFirst("^\\./", "");
		return LANGUAGES.stream().filter(language -> language.files().matcher(normalized).matches()).findFirst()
				.map(language -> language.check().apply(path, lines)).orElse(List.of());
	}

	public static List<String> javaViolations(String file, List<String> lines) {
		return slashViolations(file, lines, TEXT_BLOCK_QUOTES);
	}

	public static List<String> typeScriptViolations(String file, List<String> lines) {
		return slashViolations(file, lines, TEMPLATE_QUOTE);
	}

	/** Runs of {@code #} lines, as in YAML and shell; a shebang on the first line is not a comment. */
	public static List<String> hashViolations(String file, List<String> lines) {
		return lineRunViolations(file, lines, "#");
	}

	/** Runs of {@code --} lines, as in SQL. */
	public static List<String> sqlViolations(String file, List<String> lines) {
		return lineRunViolations(file, lines, "--");
	}

	private static List<String> lineRunViolations(String file, List<String> lines, String marker) {
		List<String> violations = new ArrayList<>();
		int runStart = -1;
		for (int i = 0; i < lines.size(); i++) {
			String line = lines.get(i).strip();
			boolean comment = line.startsWith(marker) && !(i == 0 && line.startsWith("#!"));
			if (comment && runStart < 0) {
				runStart = i;
			}
			if (!comment) {
				reportRun(violations, file, runStart, i, marker);
				runStart = -1;
			}
		}
		reportRun(violations, file, runStart, lines.size(), marker);
		return violations;
	}

	private static List<String> slashViolations(String file, List<String> lines, String multiLineQuote) {
		List<String> violations = new ArrayList<>();
		boolean inMultiLineString = false;
		int lineCommentRunStart = -1;
		for (int i = 0; i < lines.size(); i++) {
			String line = lines.get(i).strip();
			boolean lineComment = !inMultiLineString && line.startsWith("//");
			if (lineComment && lineCommentRunStart < 0) {
				lineCommentRunStart = i;
			}
			if (!lineComment) {
				reportRun(violations, file, lineCommentRunStart, i, "//");
				lineCommentRunStart = -1;
			}
			if (!inMultiLineString && line.startsWith("/*")) {
				i = checkBlockComment(violations, file, lines, i);
			} else if (!lineComment && countOf(line, multiLineQuote) % 2 == 1) {
				inMultiLineString = !inMultiLineString;
			}
		}
		reportRun(violations, file, lineCommentRunStart, lines.size(), "//");
		return violations;
	}

	/** Checks the block comment opening at {@code start} and returns the index of its closing line. */
	private static int checkBlockComment(List<String> violations, String file, List<String> lines, int start) {
		int descriptionLines = 0;
		String openTag = null;
		int openTagLine = -1;
		boolean tagReported = false;
		int i = start;
		while (true) {
			String line = lines.get(i).strip();
			boolean closes = line.contains("*/") && (i > start || line.indexOf("*/") >= 2);
			String text = commentText(line, i == start, closes);
			Matcher tag = BLOCK_TAG.matcher(text);
			if (tag.find()) {
				openTag = tag.group(1);
				openTagLine = i;
				tagReported = false;
			} else if (!text.isEmpty() && openTag != null && !tagReported) {
				violations.add(file + ":" + (openTagLine + 1) + ": block tag @" + openTag
						+ " runs past one line; " + ADVICE);
				tagReported = true;
			} else if (!text.isEmpty() && openTag == null) {
				descriptionLines++;
			}
			if (closes || i == lines.size() - 1) {
				break;
			}
			i++;
		}
		if (descriptionLines > MAX_LINES) {
			violations.add(file + ":" + (start + 1) + ": comment has " + descriptionLines
					+ " description lines, limit " + MAX_LINES + "; " + ADVICE);
		}
		return i;
	}

	/** The text of one comment line, without the opening, the closing and a leading {@code *}. */
	private static String commentText(String line, boolean opens, boolean closes) {
		String text = line;
		if (opens) {
			text = text.substring(text.startsWith("/**") ? 3 : 2);
		}
		int end = text.lastIndexOf("*/");
		if (closes && end >= 0) {
			text = text.substring(0, end);
		}
		text = text.strip();
		if (!opens && text.startsWith("*")) {
			text = text.substring(1).strip();
		}
		return text;
	}

	private static void reportRun(List<String> violations, String file, int runStart, int end, String marker) {
		int length = end - runStart;
		if (runStart >= 0 && length > MAX_LINES) {
			violations.add(file + ":" + (runStart + 1) + ": " + length + " consecutive " + marker
					+ " comment lines, limit " + MAX_LINES + "; " + ADVICE);
		}
	}

	private static int countOf(String line, String part) {
		int count = 0;
		for (int at = line.indexOf(part); at >= 0; at = line.indexOf(part, at + part.length())) {
			count++;
		}
		return count;
	}

	private record Language(Pattern files, BiFunction<String, List<String>, List<String>> check) {
		Language(String files, BiFunction<String, List<String>, List<String>> check) {
			this(Pattern.compile(files), check);
		}
	}
}
