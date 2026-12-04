package com.harvester.socialmediaharvester.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;

/**
 * Reads fixed fields out of one Raw Payload by JSON Pointer. A step written {@code [name=views]} picks the array's
 * first element whose {@code name} is {@code views}, for answers such as Meta's Insights that list metrics in an
 * order they don't promise; with no such element the value is not given. A path that is absent, or no path at all,
 * is a value not given ({@code null}); a value present in a form that can't be read is also {@code null}, with a
 * warning.
 */
final class PayloadFields {

	private static final Logger log = LoggerFactory.getLogger(PayloadFields.class);
	private static final Pattern SELECTOR = Pattern.compile("/\\[([^=\\]]+)=([^\\]]*)\\]");
	private static final DateTimeFormatter OFFSET_WITHOUT_COLON =
			DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ssXX");

	private final JsonNode content;
	private final String source;

	/** {@code source} names the payload in warnings, such as {@code youtube Post Xq8VlTnD2aA}. */
	PayloadFields(JsonNode content, String source) {
		this.content = content;
		this.source = source;
	}

	String text(String path) {
		JsonNode node = given(path);
		if (node == null) {
			return null;
		}
		if (node.isValueNode()) {
			return node.asString();
		}
		return unreadable(path, node, "text");
	}

	/** A whole count; Platforms often send them as text, such as YouTube's {@code "1523004"}. */
	Long count(String path) {
		JsonNode node = given(path);
		if (node == null) {
			return null;
		}
		if (node.isIntegralNumber()) {
			return node.longValue();
		}
		if (node.isString()) {
			try {
				return Long.parseLong(node.stringValue().trim());
			}
			catch (NumberFormatException ex) {
				return unreadable(path, node, "whole number");
			}
		}
		return unreadable(path, node, "whole number");
	}

	BigDecimal decimal(String path) {
		JsonNode node = given(path);
		if (node == null) {
			return null;
		}
		if (node.isNumber()) {
			return node.decimalValue();
		}
		if (node.isString()) {
			try {
				return new BigDecimal(node.stringValue().trim());
			}
			catch (NumberFormatException ex) {
				return unreadable(path, node, "number");
			}
		}
		return unreadable(path, node, "number");
	}

	/**
	 * An ISO-8601 instant, such as {@code 2025-12-31T18:00:05Z}, or one with its offset written without a colon, as
	 * Meta writes it: {@code 2025-12-31T18:00:05+0000}.
	 */
	Instant instant(String path) {
		JsonNode node = given(path);
		if (node == null) {
			return null;
		}
		if (node.isString()) {
			try {
				return Instant.parse(node.stringValue());
			}
			catch (DateTimeParseException ex) {
				try {
					return OffsetDateTime.parse(node.stringValue(), OFFSET_WITHOUT_COLON).toInstant();
				}
				catch (DateTimeParseException alsoNot) {
					return unreadable(path, node, "time");
				}
			}
		}
		return unreadable(path, node, "time");
	}

	private JsonNode given(String path) {
		if (path == null) {
			return null;
		}
		JsonNode node = content;
		Matcher selector = SELECTOR.matcher(path);
		int from = 0;
		while (selector.find()) {
			node = elementWith(node.at(path.substring(from, selector.start())), selector.group(1), selector.group(2));
			from = selector.end();
		}
		node = node.at(path.substring(from));
		return node.isMissingNode() || node.isNull() ? null : node;
	}

	private static JsonNode elementWith(JsonNode array, String field, String value) {
		if (array.isArray()) {
			for (JsonNode element : array) {
				if (value.equals(element.path(field).asString(null))) {
					return element;
				}
			}
		}
		return MissingNode.getInstance();
	}

	private <T> T unreadable(String path, JsonNode node, String expected) {
		log.warn("{}: the value {} at {} is no {}, so it is stored as not given", source, node, path, expected);
		return null;
	}
}
