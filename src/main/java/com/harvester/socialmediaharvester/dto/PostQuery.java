package com.harvester.socialmediaharvester.dto;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;

import com.harvester.socialmediaharvester.model.PostSort;
import com.harvester.socialmediaharvester.model.PostState;
import com.harvester.socialmediaharvester.model.PostType;

/**
 * The query string of a Posts list; every part is optional. Published dates are days ({@code 2026-01-31}), both
 * included. {@code page} counts from 0; {@code size} defaults to the configured page size.
 */
public record PostQuery(Long brandId, String platform, PostType postType, PostState state,
		@DateTimeFormat(iso = ISO.DATE) LocalDate publishedFrom, @DateTimeFormat(iso = ISO.DATE) LocalDate publishedTo,
		PostSort sort, Integer page, Integer size) {

	public int pageOrFirst() {
		return page == null ? 0 : page;
	}
}
