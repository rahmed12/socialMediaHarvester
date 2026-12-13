package com.harvester.socialmediaharvester.support;

/** What every page of the bundled frontend contains, so a test can tell the frontend answered. */
public final class FrontendPage {

	/** The element the frontend draws into, from {@code frontend/index.html}. */
	public static final String ROOT = "<div id=\"root\"></div>";

	private FrontendPage() {
	}
}
