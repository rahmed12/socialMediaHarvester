package com.harvester.socialmediaharvester.exception;

/**
 * A reason a Platform Login could not finish that the owner may fix by starting it again. Sealed, so this list is the
 * one place that decides: {@link PlatformLoginFailedException} wraps only these, and its handler covers each.
 */
public sealed interface RetryablePlatformLoginFailure permits PlatformLoginDeclinedException,
		MissingPermissionsException, PlatformRateLimitReachedException, PlatformCallFailedException {
}
