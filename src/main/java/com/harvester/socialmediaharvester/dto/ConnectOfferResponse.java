package com.harvester.socialmediaharvester.dto;

import java.util.List;

/** What a Connect Link offers its owner: the Brand they share accounts with, and each Platform they may connect. */
public record ConnectOfferResponse(String brandName, List<ConnectOptionResponse> platforms) {

	/** One Platform the owner may connect, by key (for the request that starts its login) and name. */
	public record ConnectOptionResponse(String key, String name) {
	}
}
