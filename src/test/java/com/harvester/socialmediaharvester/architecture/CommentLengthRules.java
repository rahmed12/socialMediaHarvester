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
 * a block tag to one line, and a run of {@code //} or YAML {@code #} lines to 2.
 */
public final class CommentLengthRules {

	static final int MAX_LINES = 2;
	private static final String ADVICE = "say the why in a line or two, or point to an ADR in docs/adr/";
	private static final Pattern BLOCK_TAG = Pattern.compile("^@(\\w+)");
	private static final String TEXT_BLOCK_QUOTES = "\"\"\"";

	private CommentLengthRules() {
	}

	/** Every over-limit comment in the {@code .java} files under these roots. */
	public static List<String> javaViolationsUnder(Path... roots) {
		return violationsUnder(roots, List.of(".java"), CommentLengthRules::javaViolations);
	}

	/** Every over-limit run of {@code #} lines in the {@code .yml} and {@code .yaml} files under these roots. */
	public static List<String> yamlViolationsUnder(Path... roots) {
		return violationsUnder(roots, List.of(".yml", ".yaml"), CommentLengthRules::yamlViolations);
	}

	public static List<String> javaViolations(String file, List<String> lines) {
		List<String> violations = new ArrayList<>();
		boolean inTextBlock = false;
		int lineCommentRunStart = -1;
		for (int i = 0; i < lines.size(); i++) {
			String line = lines.get(i).strip();
			boolean lineComment = !inTextBlock && line.startsWith("//");
			if (lineComment && lineCommentRunStart < 0) {
				lineCommentRunStart = i;
			}
			if (!lineComment) {
				reportRun(violations, file, lineCommentRunStart, i, "//");
				lineCommentRunStart = -1;
			}
			if (!inTextBlock && line.startsWith("/*")) {
				i = checkBlockComment(violations, file, lines, i);
			} else if (!lineComment && countOf(line, TEXT_BLOCK_QUOTES) % 2 == 1) {
				inTextBlock = !inTextBlock;
			}
		}
		reportRun(violations, file, lineCommentRunStart, lines.size(), "//");
		return violations;
	}

	public static List<String> yamlViolations(String file, List<String> lines) {
		List<String> violations = new ArrayList<>();
		int runStart = -1;
		for (int i = 0; i < lines.size(); i++) {
			boolean comment = lines.get(i).strip().startsWith("#");
			if (comment && runStart < 0) {
				runStart = i;
			}
			if (!comment) {
				reportRun(violations, file, runStart, i, "#");
				runStart = -1;
			}
		}
		reportRun(violations, file, runStart, lines.size(), "#");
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

	private static List<String> violationsUnder(Path[] roots, List<String> extensions,
			BiFunction<String, List<String>, List<String>> check) {
		List<String> violations = new ArrayList<>();
		for (Path root : roots) {
			try (Stream<Path> files = Files.walk(root)) {
				for (Path file : files.filter(path -> extensions.stream().anyMatch(path.toString()::endsWith))
						.sorted().toList()) {
					violations.addAll(check.apply(file.toString(), Files.readAllLines(file)));
				}
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}
		return violations;
	}
}
