package com.harvester.socialmediaharvester.model;

/**
 * A Handle as the Handles screen and a Brand's Handles tab list it, with its Brand's name and whether it is an
 * Authorized Handle (it has an Active Authorization).
 */
public record HandleInBrand(long id, long brandId, String brandName, String platformKey, String platformAccountId,
		String name, HandleStatus status, boolean authorized) {
}
