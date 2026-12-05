package com.harvester.socialmediaharvester.model;

import java.util.List;

/** A Brand as the Brands list shows it: its Handle counts per Platform. */
public record BrandOverview(Brand brand, List<BrandPlatformCount> platforms) {
}
