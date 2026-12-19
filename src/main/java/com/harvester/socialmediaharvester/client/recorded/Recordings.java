package com.harvester.socialmediaharvester.client.recorded;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

public final class Recordings {

	public static final String DIRECTORY = "platform-responses/";

	private Recordings() {
	}

	public static String read(String recording) {
		String resource = DIRECTORY + recording;
		try (InputStream body = Recordings.class.getClassLoader().getResourceAsStream(resource)) {
			if (body == null) {
				throw new IllegalArgumentException("No recorded response " + resource);
			}
			return new String(body.readAllBytes(), StandardCharsets.UTF_8);
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Could not read " + resource, ex);
		}
	}
}
