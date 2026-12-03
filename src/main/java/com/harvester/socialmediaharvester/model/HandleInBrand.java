package com.harvester.socialmediaharvester.model;

/** A Handle as the Handles screen and a Brand's Handles tab list it, with its Brand's name. */
public record HandleInBrand(long id, long brandId, String brandName, String platformKey, String platformAccountId,
		String name, HandleStatus status) {
}
