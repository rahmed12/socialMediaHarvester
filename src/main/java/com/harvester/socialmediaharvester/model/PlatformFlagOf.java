package com.harvester.socialmediaharvester.model;

/** One Platform's switch, with the Platform it belongs to. */
public record PlatformFlagOf(String platformKey, String platformName, PlatformFlag flag) {
}
