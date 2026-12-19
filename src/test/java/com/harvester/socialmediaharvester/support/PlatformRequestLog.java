package com.harvester.socialmediaharvester.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * A file with a line for each request a {@link PlatformApiStub} answers: method, path and query, and the answer's
 * status, such as {@code GET /youtube/v3/videos?part=snippet&id=x 200}. Written as each one is answered.
 */
final class PlatformRequestLog implements PlatformApiStub.Listener {

	private final Path file;

	PlatformRequestLog(Path file) {
		this.file = file;
	}

	@Override
	public synchronized void answered(String method, String target, int status) {
		try {
			Files.writeString(file, method + " " + target + " " + status + "\n", StandardOpenOption.CREATE,
					StandardOpenOption.APPEND);
		}
		catch (IOException failure) {
			throw new UncheckedIOException("Could not write " + file, failure);
		}
	}
}
