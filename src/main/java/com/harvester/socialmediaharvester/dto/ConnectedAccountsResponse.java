package com.harvester.socialmediaharvester.dto;

import java.util.List;

/** The accounts connected on a Platform, by name; empty when the owner picked nothing. */
public record ConnectedAccountsResponse(String platformName, List<String> connected) {
}
