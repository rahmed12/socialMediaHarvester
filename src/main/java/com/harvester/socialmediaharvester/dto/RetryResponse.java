package com.harvester.socialmediaharvester.dto;

/**
 * The Platform Login a problem lets the owner start again, by the Platform's key. The Connect Link's token is not
 * here: the frontend has it from the link's own address.
 */
public record RetryResponse(String platformKey) {
}
