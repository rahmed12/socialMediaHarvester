package com.harvester.socialmediaharvester.exception;

/**
 * A Connect step found no Platform Login of a Connect Link opened in this browser: the OAuth {@code state} came back
 * wrong, or the session holds no login, grant or connected accounts for the step.
 */
public class PlatformLoginNotMatchedException extends RuntimeException {

	public PlatformLoginNotMatchedException() {
		super("No Platform Login of this browser's Connect Link matches");
	}
}
