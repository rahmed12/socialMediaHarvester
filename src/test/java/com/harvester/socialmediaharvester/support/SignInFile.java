package com.harvester.socialmediaharvester.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;

/**
 * A file of {@code export NAME='value'} lines to {@code source}, so sign-in values reach a shell without ever being
 * printed. Readable by its owner only.
 */
final class SignInFile {

	private SignInFile() {
	}

	/** Writes {@code variables}, in their iteration order, to a new owner-only {@code file}. */
	static void write(Path file, Map<String, String> variables) {
		StringBuilder text = new StringBuilder();
		variables.forEach((name, value) -> text.append("export ").append(name).append('=').append(quoted(value))
				.append('\n'));
		try {
			Files.deleteIfExists(file);
			Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
			Files.writeString(file, text);
		}
		catch (IOException failure) {
			throw new UncheckedIOException("Could not write " + file, failure);
		}
	}

	/** Single quotes keep everything literal; a single quote itself ends them, is escaped, and they start again. */
	private static String quoted(String value) {
		return "'" + value.replace("'", "'\\''") + "'";
	}
}
