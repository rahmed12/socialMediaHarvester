package com.harvester.socialmediaharvester.dto;

import com.harvester.socialmediaharvester.model.HandleStatus;

/** A Handle with its Brand and Platform. */
public record HandleResponse(long id, long brandId, String brandName, String platform, String platformName,
		String platformAccountId, String name, HandleStatus status) {
}
