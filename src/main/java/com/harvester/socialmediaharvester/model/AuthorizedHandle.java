package com.harvester.socialmediaharvester.model;

/**
 * An account an owner picked through a Connect Link, now an Authorized Handle. {@code keptUnderAnotherBrand} is
 * true when the Handle was already tracked under a Brand other than the link's, and stays there.
 */
public record AuthorizedHandle(GrantableAccount account, long handleId, boolean keptUnderAnotherBrand) {
}
