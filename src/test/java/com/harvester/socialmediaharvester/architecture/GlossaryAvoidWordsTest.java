package com.harvester.socialmediaharvester.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * No file name or identifier in main code or the frontend uses one of GLOSSARY.md's Avoid words (CODING_STANDARDS.md,
 * Naming). The words are read from the glossary; a word inside one of its terms, such as Platform Login, is fine.
 */
class GlossaryAvoidWordsTest {

	private static final Path GLOSSARY = Path.of("GLOSSARY.md");
	private static final Path JAVA = Path.of("src/main/java");
	private static final Path FRONTEND = Path.of("frontend/src");
	private static final Path PLATFORMS = JAVA.resolve("com/harvester/socialmediaharvester/platform");

	// Also ordinary words for something else in code (a web page, a token, a WebClient, a quota bucket): review judges.
	private static final Set<String> WORDS_WITH_ANOTHER_MEANING = Set.of("page", "token", "link", "client", "window",
			"owner", "media", "size", "kind", "content", "interval", "format", "channel", "entity", "profile",
			"connection", "item", "batch", "fetch", "result", "connector", "runner", "support", "provider", "bucket");
	// Framework names we call but cannot rename: Spring Security's form sign-in and Spring's content type.
	private static final Set<String> FRAMEWORK_NAMES = Set.of("formLogin", "loginPage", "MediaType");
	// Inside a Platform's package these quote its API, which the glossary allows (Rate Limit: Quota).
	private static final Set<String> PLATFORM_API_WORDS = Set.of("quota", "media type");

	private static final Pattern TERM = Pattern.compile("^\\*\\*(.+)\\*\\*:", Pattern.MULTILINE);
	private static final Pattern AVOID = Pattern.compile("^_Avoid_:(.*)$", Pattern.MULTILINE);
	private static final Pattern PARENTHESES = Pattern.compile("\\([^)]*\\)");
	private static final Pattern COMMENT_OR_LITERAL = Pattern.compile(
			"\"\"\"[\\s\\S]*?\"\"\"|\"(?:\\\\.|[^\"\\\\\\n])*\""
			+ "|'(?:\\\\.|[^'\\\\\\n])*'|`(?:\\\\.|[^`\\\\])*`|/\\*[\\s\\S]*?\\*/|//[^\\n]*");
	private static final Pattern IMPORT_OR_PACKAGE =
			Pattern.compile("^\\s*(?:import|package)\\b.*$", Pattern.MULTILINE);
	private static final Pattern HTML_ENTITY = Pattern.compile("&\\w+;");
	private static final Pattern JSX_TEXT = Pattern.compile("[>}][^<>{}();=]*[<{]");
	private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
	private static final Pattern WORD = Pattern.compile("[A-Z]+(?![a-z])|[A-Z]?[a-z]+|[0-9]+");

	@Test
	void noNameUsesAnAvoidWord() throws IOException {
		String glossary = Files.readString(GLOSSARY);
		List<List<String>> terms = TERM.matcher(glossary).results().map(term -> words(term.group(1))).toList();
		List<String> avoidWords = AVOID.matcher(glossary).results()
				.flatMap(line -> Arrays.stream(PARENTHESES.matcher(line.group(1)).replaceAll("").split(",")))
				.map(String::strip).filter(word -> !word.isEmpty()).toList();
		assertThat(avoidWords).as("Avoid words read from GLOSSARY.md").contains("Connected Account", "Login");
		List<String> platformNames = platformNames();

		Set<String> uses = new TreeSet<>();
		for (Path file : sourceFiles()) {
			boolean inAPlatform = file.startsWith(PLATFORMS);
			Set<String> names = new TreeSet<>(identifiers(file));
			names.add(file.getFileName().toString().split("\\.")[0]);
			for (String name : names) {
				List<String> words = withPlatformNamesAsPlatform(words(name), platformNames);
				boolean[] inATerm = inATerm(words, terms);
				for (String avoid : avoidWords) {
					List<String> avoided = words(avoid);
					String phrase = String.join(" ", avoided);
					boolean checked = !(avoided.size() == 1 && WORDS_WITH_ANOTHER_MEANING.contains(phrase))
							&& !(inAPlatform && PLATFORM_API_WORDS.contains(phrase));
					if (checked && usesOutsideATerm(words, inATerm, avoided)) {
						uses.add(file + ": " + name + " uses \"" + avoid + "\"");
					}
				}
			}
		}

		assertThat(uses).as("names that use a GLOSSARY.md Avoid word; use the glossary's term").isEmpty();
	}

	private static List<String> words(String text) {
		return WORD.matcher(text).results().map(word -> word.group().toLowerCase(Locale.ROOT)).toList();
	}

	/** {@code YouTubeLogin} reads as {@code PlatformLogin}: one Platform's instance of the term. */
	private static List<String> withPlatformNamesAsPlatform(List<String> words, List<String> platformNames) {
		List<String> collapsed = new ArrayList<>();
		int i = 0;
		while (i < words.size()) {
			int matched = platformNameLength(words, i, platformNames);
			collapsed.add(matched > 0 ? "platform" : words.get(i));
			i += Math.max(matched, 1);
		}
		return collapsed;
	}

	private static int platformNameLength(List<String> words, int start, List<String> platformNames) {
		StringBuilder joined = new StringBuilder();
		for (int end = start; end < words.size(); end++) {
			joined.append(words.get(end));
			if (platformNames.contains(joined.toString())) {
				return end - start + 1;
			}
		}
		return 0;
	}

	private static boolean[] inATerm(List<String> words, List<List<String>> terms) {
		boolean[] covered = new boolean[words.size()];
		for (List<String> term : terms) {
			for (int start : occurrences(words, term)) {
				Arrays.fill(covered, start, start + term.size(), true);
			}
		}
		return covered;
	}

	private static boolean usesOutsideATerm(List<String> words, boolean[] inATerm, List<String> avoided) {
		for (int start : occurrences(words, avoided)) {
			for (int i = start; i < start + avoided.size(); i++) {
				if (!inATerm[i]) {
					return true;
				}
			}
		}
		return false;
	}

	private static List<Integer> occurrences(List<String> words, List<String> run) {
		List<Integer> starts = new ArrayList<>();
		for (int start = 0; start + run.size() <= words.size(); start++) {
			if (startsAt(words, start, run)) {
				starts.add(start);
			}
		}
		return starts;
	}

	/** A plural counts: {@code ConnectedAccounts} uses "Connected Account". */
	private static boolean startsAt(List<String> words, int start, List<String> run) {
		for (int i = 0; i < run.size(); i++) {
			String word = words.get(start + i);
			String wanted = run.get(i);
			if (!word.equals(wanted) && !word.equals(wanted + "s") && !word.equals(wanted + "es")) {
				return false;
			}
		}
		return true;
	}

	private static Set<String> identifiers(Path file) {
		String code = COMMENT_OR_LITERAL.matcher(read(file)).replaceAll(" ");
		code = IMPORT_OR_PACKAGE.matcher(code).replaceAll("");
		if (file.toString().endsWith(".tsx")) {
			code = JSX_TEXT.matcher(HTML_ENTITY.matcher(code).replaceAll(" ")).replaceAll(" ");
		}
		Set<String> names = new TreeSet<>();
		Matcher identifier = IDENTIFIER.matcher(code);
		while (identifier.find()) {
			if (!FRAMEWORK_NAMES.contains(identifier.group())) {
				names.add(identifier.group());
			}
		}
		return names;
	}

	private static List<Path> sourceFiles() throws IOException {
		try (Stream<Path> java = Files.walk(JAVA); Stream<Path> frontend = Files.walk(FRONTEND)) {
			return Stream.concat(java, frontend).filter(Files::isRegularFile)
					.filter(file -> file.toString().matches(".*\\.(java|tsx?|jsx?)$")).toList();
		}
	}

	private static List<String> platformNames() throws IOException {
		try (Stream<Path> packages = Files.list(PLATFORMS)) {
			return packages.filter(Files::isDirectory).map(dir -> dir.getFileName().toString()).toList();
		}
	}

	private static String read(Path file) {
		try {
			return Files.readString(file);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
