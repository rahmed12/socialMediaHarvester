package com.harvester.socialmediaharvester.service;

import java.net.URI;
import java.util.List;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.config.ConnectProperties;
import com.harvester.socialmediaharvester.model.Brand;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.ConnectOffer;
import com.harvester.socialmediaharvester.model.AuthorizedHandle;
import com.harvester.socialmediaharvester.model.PlatformGrant;

import reactor.core.publisher.Mono;

/**
 * An account owner's way through a Connect Link: pick a Platform, run its Platform Login, then pick the accounts to
 * connect. Every step needs the link to be usable still; each fails with {@code ConnectLinkNotUsableException}
 * otherwise, and with {@code UnknownPlatformException} or {@code PlatformSwitchedOffException} for a Platform
 * without a usable Platform Login.
 */
@Service
public class ConnectService {

	/** Where each Platform sends the owner back: this, then the Platform's key. */
	public static final String CALLBACK_PATH = "/connect/callback/";

	private final ConnectLinkService links;
	private final BrandService brands;
	private final PlatformRegistry platforms;
	private final AuthorizationService authorizations;
	private final ConnectProperties settings;
	private final RateLimitService rateLimits;

	public ConnectService(ConnectLinkService links, BrandService brands, PlatformRegistry platforms,
			AuthorizationService authorizations, ConnectProperties settings, RateLimitService rateLimits) {
		this.links = links;
		this.brands = brands;
		this.platforms = platforms;
		this.authorizations = authorizations;
		this.settings = settings;
		this.rateLimits = rateLimits;
	}

	public Mono<ConnectOffer> offer(String linkToken) {
		return links.findUsable(linkToken)
				.flatMap(link -> brands.find(link.brandId()))
				.map(Brand::name)
				.map(brandName -> new ConnectOffer(brandName, platforms.withLogin()));
	}

	/** The Platform's consent page; the owner comes back to the callback with {@code state} unchanged. */
	public Mono<URI> startPlatformLogin(String linkToken, String platformKey, String state) {
		return links.findUsable(linkToken)
				.map(link -> platforms.loginFor(platformKey).consentPage(returnAddress(platformKey), state));
	}

	/**
	 * Charges the Platform Login's calls to the Platform's Rate Limit as a Manual Run's, since a person is waiting.
	 * Also fails with {@code MissingPermissionsException}, {@code PlatformRateLimitReachedException} and
	 * {@code PlatformCallFailedException}.
	 */
	public Mono<PlatformGrant> finishPlatformLogin(String linkToken, String platformKey, String code) {
		return links.findUsable(linkToken)
				.flatMap(link -> platforms.loginFor(platformKey).finish(code, returnAddress(platformKey),
						rateLimits.counterFor(platforms.switchedOn(platformKey), CollectionRunKind.MANUAL)));
	}

	/** Makes each picked account of the grant an Authorized Handle; see {@link AuthorizationService#grant}. */
	public Mono<List<AuthorizedHandle>> connect(String linkToken, String platformKey, PlatformGrant grant,
			List<String> pickedAccountIds) {
		return links.findUsable(linkToken)
				.flatMap(link -> authorizations.grant(link, platformKey, grant, pickedAccountIds));
	}

	private URI returnAddress(String platformKey) {
		return URI.create(settings.publicUrl().replaceAll("/+$", "") + CALLBACK_PATH + platformKey);
	}
}
