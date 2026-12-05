package com.harvester.socialmediaharvester.dto;

/**
 * One Platform switch on the Rate Limits screen, such as Facebook's {@code facebook.public-pages-enabled}.
 *
 * @param setting the switch as the settings file names it
 * @param meaning what the switch allows when on
 */
public record PlatformFlagResponse(String platform, String platformName, String setting, String meaning,
		boolean on) {
}
