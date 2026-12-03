package com.harvester.socialmediaharvester.model;

/**
 * A switch in a Platform's settings file that people working the Rate Limits need to see, such as Facebook's
 * {@code facebook.public-pages-enabled}.
 *
 * @param setting the switch as the settings file names it
 * @param meaning what the switch allows when on, in plain words
 * @param on whether it is on
 */
public record PlatformFlag(String setting, String meaning, boolean on) {
}
