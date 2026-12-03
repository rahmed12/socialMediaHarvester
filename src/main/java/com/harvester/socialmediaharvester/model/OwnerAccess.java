package com.harvester.socialmediaharvester.model;

/**
 * What a Collection Run of an Authorized Handle reads Private Data with: the Handle's Active Authorization and its
 * working access token, which prints as {@value Secret#MASK}.
 */
public record OwnerAccess(long authorizationId, Secret accessToken) {
}
