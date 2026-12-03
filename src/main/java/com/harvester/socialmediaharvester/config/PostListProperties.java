package com.harvester.socialmediaharvester.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Positive;

/**
 * Paging of the Posts lists (a Handle's Posts tab and the Posts screen).
 *
 * @param defaultPageSize how many Posts a page holds when the request doesn't say
 * @param maxPageSize the most Posts a request may ask for in one page
 */
@Validated
@ConfigurationProperties(PostListProperties.PREFIX)
public record PostListProperties(@Positive int defaultPageSize, @Positive int maxPageSize) {

	public static final String PREFIX = "harvester.post-list";
}
