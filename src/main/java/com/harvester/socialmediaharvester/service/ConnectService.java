package com.harvester.socialmediaharvester.service;

import java.net.URI;
import java.util.List;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.config.ConnectProperties;
import com.harvester.socialmediaharvester.exception.ConnectOptionNotFoundException;
import com.harvester.socialmediaharvester.exception.NotAReturnAddressException;
import com.harvester.socialmediaharvester.exception.UnknownPlatformException;
import com.harvester.socialmediaharvester.model.Brand;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.ConnectOffer;
import com.harvester.socialmediaharvester.model.AuthorizedHandle;
import com.harvester.socialmediaharvester.model.PlatformGrant;

import reactor.core.publisher.Mono;

/**
 * An account owner's way through a Connect Link: pick a Platform, run its Platform Login, pick the accounts to connect.
 * Steps fail with {@code ConnectLinkNotUsableException}, or {@link ConnectOptionNotFoundException} for no Platform.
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
				.map(brandName -> new ConnectOffer(brandName, platforms.withPlatformLogin()));
	}

	/** The Platform's consent page; the owner comes back to the callback with {@code state} unchanged. */
	public Mono<URI> startPlatformLogin(String linkToken, String platformKey, String state) {
		return links.findUsable(linkToken)
				.map(link -> platforms.platformLoginFor(platformKey).consentPage(returnAddress(platformKey), state))
				.onErrorMap(UnknownPlatformException.class, unknown -> new ConnectOptionNotFoundException());
	}

	/**
	 * Charges the Platform Login's calls to the Rate Limit as a Manual Run's, since a person is waiting.
	 * Also fails with {@code MissingPermissionsException}, a reached Rate Limit or a failed Platform call.
	 */
	public Mono<PlatformGrant> finishPlatformLogin(String linkToken, String platformKey, String code) {
		return links.findUsable(linkToken)
				.flatMap(link -> platforms.platformLoginFor(platformKey).finish(code, returnAddress(platformKey),
						rateLimits.counterFor(platforms.switchedOn(platformKey), CollectionRunKind.MANUAL)))
				.onErrorMap(UnknownPlatformException.class, unknown -> new ConnectOptionNotFoundException());
	}

	/** Makes each picked account of the grant an Authorized Handle; see {@link AuthorizationService#grant}. */
	public Mono<List<AuthorizedHandle>> connect(String linkToken, String platformKey, PlatformGrant grant,
			List<String> pickedAccountIds) {
		return links.findUsable(linkToken)
				.flatMap(link -> authorizations.grant(link, platformKey, grant, pickedAccountIds));
	}

	public URI ownReturnAddress(String address) {
		return platforms.withPlatformLogin().stream()
				.map(platform -> returnAddress(platform.key()))
				.filter(own -> own.toString().equals(address))
				.findFirst()
				.orElseThrow(NotAReturnAddressException::new);
	}

	private URI returnAddress(String platformKey) {
		return URI.create(settings.publicUrl().replaceAll("/+$", "") + CALLBACK_PATH + platformKey);
	}
}
