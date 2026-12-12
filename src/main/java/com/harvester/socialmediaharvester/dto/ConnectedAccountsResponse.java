package com.harvester.socialmediaharvester.dto;

import java.util.List;

/**
 * The accounts connected, by name, and the link they were connected through, so the owner can go back to it and
 * connect another Platform. The link's token is the one already in the owner's address bar.
 */
public record ConnectedAccountsResponse(String platformName, List<String> connected, String linkToken) {

	/** Leaves out the link's token, a bearer value. */
	@Override
	public String toString() {
		return "ConnectedAccountsResponse[platformName=" + platformName + ", connected=" + connected
				+ ", linkToken=****]";
	}
}
