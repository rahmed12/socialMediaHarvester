package com.harvester.socialmediaharvester.model;

/** A Connect Link with the name of the Brand it is scoped to, as Connect Link lists show it. */
public record ConnectLinkOfBrand(ConnectLink link, String brandName) {
}
