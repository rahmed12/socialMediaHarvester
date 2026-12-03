package com.harvester.socialmediaharvester.model;

import java.util.List;

/** What an opened Connect Link offers its owner: one Connect option per switched-on Platform with a Platform Login. */
public record ConnectOffer(String brandName, List<PlatformDescription> platforms) {
}
