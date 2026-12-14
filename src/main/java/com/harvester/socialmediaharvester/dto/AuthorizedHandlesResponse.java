package com.harvester.socialmediaharvester.dto;

import java.util.List;

/** The Handles an owner's pick authorized on a Platform, by account name; empty when they picked nothing. */
public record AuthorizedHandlesResponse(String platformName, List<String> connected) {
}
