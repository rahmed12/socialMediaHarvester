package com.harvester.socialmediaharvester.service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.config.ConnectProperties;
import com.harvester.socialmediaharvester.exception.ConnectLinkNotFoundException;
import com.harvester.socialmediaharvester.exception.ConnectLinkNotUsableException;
import com.harvester.socialmediaharvester.model.ConnectLink;
import com.harvester.socialmediaharvester.model.ConnectLinkOfBrand;
import com.harvester.socialmediaharvester.model.ConnectLinkState;
import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.repository.ConnectLinkListRepository;
import com.harvester.socialmediaharvester.repository.ConnectLinkRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Connect Links: created by an Admin for one Brand, usable by anyone holding the address until they expire
 * ({@code harvester.connect.link-lifetime-hours}) or are cancelled, for as many Platform Logins as the owner runs.
 */
@Service
public class ConnectLinkService {

	private static final int TOKEN_BYTES = 32;

	private final ConnectLinkRepository links;
	private final ConnectLinkListRepository linkLists;
	private final BrandService brands;
	private final ConnectProperties settings;
	private final Clock clock;
	private final SecureRandom random = new SecureRandom();

	public ConnectLinkService(ConnectLinkRepository links, ConnectLinkListRepository linkLists, BrandService brands,
			ConnectProperties settings, Clock clock) {
		this.links = links;
		this.linkLists = linkLists;
		this.brands = brands;
		this.settings = settings;
		this.clock = clock;
	}

	/** Fails with {@code BrandNotFoundException}. */
	public Mono<ConnectLinkOfBrand> create(long brandId) {
		return brands.find(brandId)
				.flatMap(brand -> {
					Instant now = clock.instant();
					return links.create(newToken(), brand.id(), now, now.plus(settings.linkLifetime()))
							.map(link -> new ConnectLinkOfBrand(link, brand.name()));
				});
	}

	/** The Brand's Connect Links, newest first. Fails with {@code BrandNotFoundException}. */
	public Flux<ConnectLinkOfBrand> findAllOfBrand(long brandId) {
		return brands.find(brandId)
				.flatMapMany(brand -> links.findAllOfBrand(brandId)
						.map(link -> new ConnectLinkOfBrand(link, brand.name())));
	}

	/** Every Brand's Connect Links, newest first, for the Authorizations & Connect Links screen. */
	public Flux<ConnectLinkOfBrand> findAll() {
		return linkLists.findAll();
	}

	/** Stops the link working; cancelling it again changes nothing. Fails with {@link ConnectLinkNotFoundException}. */
	public Mono<Void> cancel(long id) {
		return links.findById(id)
				.switchIfEmpty(Mono.error(ConnectLinkNotFoundException::new))
				.flatMap(link -> links.cancel(link.id(), clock.instant()));
	}

	/** The link with this token while it works. Fails with {@link ConnectLinkNotUsableException}. */
	public Mono<ConnectLink> findUsable(String token) {
		return links.findByToken(token)
				.filter(link -> link.stateAt(clock.instant()) == ConnectLinkState.USABLE)
				.switchIfEmpty(Mono.error(ConnectLinkNotUsableException::new));
	}

	public ConnectLinkState stateOf(ConnectLink link) {
		return link.stateAt(clock.instant());
	}

	private Secret newToken() {
		byte[] bytes = new byte[TOKEN_BYTES];
		random.nextBytes(bytes);
		return new Secret(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
	}
}
