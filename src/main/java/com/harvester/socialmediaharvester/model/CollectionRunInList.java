package com.harvester.socialmediaharvester.model;

/** A Collection Run as the Collection Runs screen lists it, with its Handle, Brand and Platform. */
public record CollectionRunInList(CollectionRun run, String handleName, long brandId, String brandName,
		String platformKey) {
}
