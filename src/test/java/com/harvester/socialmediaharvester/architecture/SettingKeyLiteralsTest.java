package com.harvester.socialmediaharvester.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.ConfigurationProperties;

import com.harvester.socialmediaharvester.SocialMediaHarvesterApplication;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/**
 * No Java source copies a settings key out of YAML: error messages and tests build it from the settings record's
 * {@code PREFIX}. Read from source, since the compiler inlines constants and the bytecode can't tell a literal from
 * {@code PREFIX}.
 */
class SettingKeyLiteralsTest {

	private static final List<Path> SOURCE_ROOTS = List.of(Path.of("src/main/java"), Path.of("src/test/java"));
	private static final Pattern OWN_PREFIX_DECLARATION = Pattern.compile("\\bPREFIX\\s*=\\s*$");

	@Test
	void noStringLiteralSpellsOutASettingsKey() {
		Map<String, JavaClass> recordsByPrefix = new ClassFileImporter()
				.withImportOption(new ImportOption.DoNotIncludeTests())
				.importPackagesOf(SocialMediaHarvesterApplication.class).stream()
				.filter(javaClass -> javaClass.isAnnotatedWith(ConfigurationProperties.class))
				.collect(Collectors.toMap(GenericCodingRules::annotatedPrefix, javaClass -> javaClass));
		assertThat(recordsByPrefix).as("settings records found").isNotEmpty();

		List<String> copies = new ArrayList<>();
		for (Path file : javaFiles()) {
			String source = read(file);
			for (Literal literal : stringLiterals(source)) {
				recordsByPrefix.forEach((prefix, settings) -> {
					if (spellsOut(literal.text(), prefix) && !isOwnDeclaration(file, source, literal, settings)) {
						copies.add(file + ":" + literal.line(source) + " \"" + literal.text().strip().replace('\n', ' ')
								+ "\" spells out " + prefix + "; use " + settings.getSimpleName() + ".PREFIX");
					}
				});
			}
		}

		assertThat(copies).as("string literals that copy a settings key").isEmpty();
	}

	/** The prefix as a whole key segment: {@code harvester.db} in {@code "harvester.db.port"}, not in {@code dbx}. */
	private static boolean spellsOut(String literal, String prefix) {
		return Pattern.compile("(?<![\\w.-])" + Pattern.quote(prefix) + "(?![\\w-])").matcher(literal).find();
	}

	private static boolean isOwnDeclaration(Path file, String source, Literal literal, JavaClass settings) {
		Path ownFile = Path.of("src/main/java", settings.getName().replace('.', '/') + ".java");
		return file.equals(ownFile) && OWN_PREFIX_DECLARATION.matcher(source.substring(0, literal.start())).find();
	}

	private static List<Path> javaFiles() {
		return SOURCE_ROOTS.stream().flatMap(root -> {
			try (Stream<Path> files = Files.walk(root)) {
				return files.filter(file -> file.toString().endsWith(".java")).toList().stream();
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}).toList();
	}

	private static String read(Path file) {
		try {
			return Files.readString(file);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** A string literal's text, escapes as written, and where its opening quote is. */
	record Literal(int start, String text) {
		int line(String source) {
			return (int) source.substring(0, start).chars().filter(c -> c == '\n').count() + 1;
		}
	}

	/** Every string literal and text block, skipping comments and character literals. */
	static List<Literal> stringLiterals(String source) {
		List<Literal> literals = new ArrayList<>();
		int i = 0;
		while (i < source.length()) {
			if (source.startsWith("//", i)) {
				int end = source.indexOf('\n', i);
				i = end < 0 ? source.length() : end;
			} else if (source.startsWith("/*", i)) {
				i = source.indexOf("*/", i + 2) + 2;
			} else if (source.startsWith("\"\"\"", i)) {
				int end = closing(source, i + 3, "\"\"\"");
				literals.add(new Literal(i, source.substring(i + 3, end)));
				i = end + 3;
			} else if (source.charAt(i) == '"' || source.charAt(i) == '\'') {
				String quote = String.valueOf(source.charAt(i));
				int end = closing(source, i + 1, quote);
				if (quote.equals("\"")) {
					literals.add(new Literal(i, source.substring(i + 1, end)));
				}
				i = end + 1;
			} else {
				i++;
			}
		}
		return literals;
	}

	private static int closing(String source, int from, String quote) {
		int i = from;
		while (!source.startsWith(quote, i)) {
			i += source.charAt(i) == '\\' ? 2 : 1;
		}
		return i;
	}
}
