package com.harvester.buildtools.changedlines;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The lines file scripts/mutation-test writes: per line, a source path and a line number, or {@code *} for all. */
final class ChangedLines {

	private static final String WHOLE_FILE = "*";

	private final Set<String> wholeFiles = new HashSet<>();
	private final Set<String> lines = new HashSet<>();

	private ChangedLines() {
	}

	static ChangedLines read(Path file) {
		List<String> entries;
		try {
			entries = Files.readAllLines(file);
		} catch (IOException e) {
			throw new UncheckedIOException("CHANGED_LINES cannot read its lines file " + file, e);
		}
		ChangedLines changedLines = new ChangedLines();
		for (String entry : entries) {
			if (!entry.isBlank()) {
				changedLines.add(file, entry);
			}
		}
		return changedLines;
	}

	boolean contains(String path, int line) {
		return wholeFiles.contains(path) || lines.contains(path + " " + line);
	}

	private void add(Path file, String entry) {
		int space = entry.lastIndexOf(' ');
		String line = entry.substring(space + 1);
		if (space < 1 || !(line.equals(WHOLE_FILE) || line.matches("[0-9]+"))) {
			throw new IllegalArgumentException(
					"CHANGED_LINES expects 'path line' or 'path *' in " + file + ", not: " + entry);
		}
		if (line.equals(WHOLE_FILE)) {
			wholeFiles.add(entry.substring(0, space));
		} else {
			lines.add(entry);
		}
	}
}
