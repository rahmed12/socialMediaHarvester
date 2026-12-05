package com.harvester.socialmediaharvester.model;

/**
 * Which Handles one Manual Run covers (GLOSSARY.md): one Handle, one Brand on one Platform, one Brand on all its
 * Platforms, or a whole Platform. Each Handle covered gets its own Collection Run.
 */
public sealed interface ManualRunScope {

	record OneHandle(long handleId) implements ManualRunScope {
	}

	record BrandOnPlatform(long brandId, String platformKey) implements ManualRunScope {
	}

	record WholeBrand(long brandId) implements ManualRunScope {
	}

	record WholePlatform(String platformKey) implements ManualRunScope {
	}
}
