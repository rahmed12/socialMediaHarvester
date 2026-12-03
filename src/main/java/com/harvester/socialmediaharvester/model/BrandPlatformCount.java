package com.harvester.socialmediaharvester.model;

/**
 * A Brand's Handles on one Platform, removed ones left out: how many there are, how many are Authorized Handles
 * and how many are Stopped Handles.
 */
public record BrandPlatformCount(long brandId, String platformKey, long handles, long authorized, long stopped) {
}
