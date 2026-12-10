package com.harvester.socialmediaharvester.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * The pre-commit hook refuses an obvious SQL concatenation with the words PMD's rule prints in the build, so both
 * teach the same fix. The message is written in both files; this keeps the two copies the same.
 */
class SqlHookMessageTest {

	private static final String RULE = "SqlValueConcatenated";
	private static final Path RULESET = Path.of("config/pmd/sql-rules.xml");
	private static final Path HOOK = Path.of("scripts/git-hooks/pre-commit");
	private static final Pattern HOOK_MESSAGE = Pattern.compile(
			"check_pattern \"(" + RULE + ":(?:[^\"\\\\]|\\\\.)*)\"");
	private static final Pattern BASH_ESCAPE = Pattern.compile("\\\\([\"\\\\$`])");

	@Test
	void theHookRefusesWithTheMessagePmdPrints() throws Exception {
		assertThat(hookMessage()).isEqualTo(RULE + ": " + pmdMessage());
	}

	/** The rule's message as the build shows it: MessageFormat applied, and the period the Maven plugin adds. */
	private static String pmdMessage() throws Exception {
		NodeList rules = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(RULESET.toFile())
				.getElementsByTagName("rule");
		for (int i = 0; i < rules.getLength(); i++) {
			Element rule = (Element) rules.item(i);
			if (rule.getAttribute("name").equals(RULE)) {
				return new MessageFormat(rule.getAttribute("message")).format(new Object[0]) + ".";
			}
		}
		throw new AssertionError(RULE + " not found in " + RULESET);
	}

	/** The hook's message as bash prints it, from its double-quoted check_pattern argument. */
	private static String hookMessage() throws IOException {
		Matcher message = HOOK_MESSAGE.matcher(Files.readString(HOOK));
		assertThat(message.find()).as("a check_pattern for " + RULE + " in " + HOOK).isTrue();
		return BASH_ESCAPE.matcher(message.group(1)).replaceAll("$1");
	}
}
