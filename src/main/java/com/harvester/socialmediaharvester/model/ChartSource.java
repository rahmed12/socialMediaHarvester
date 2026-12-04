package com.harvester.socialmediaharvester.model;

/**
 * Where a chart day's metric comes from: each Post's Private value when Private Data gives it, otherwise its Public
 * one. {@code MIXED} is a day whose total adds Private values of some Posts to Public values of others.
 */
public enum ChartSource {
	PUBLIC, PRIVATE, MIXED;

	/**
	 * The source of a total over {@code privatePosts} Private values and {@code publicPosts} Public ones;
	 * {@code null} when it has neither.
	 */
	public static ChartSource of(long privatePosts, long publicPosts) {
		if (privatePosts > 0) {
			return publicPosts > 0 ? MIXED : PRIVATE;
		}
		return publicPosts > 0 ? PUBLIC : null;
	}
}
