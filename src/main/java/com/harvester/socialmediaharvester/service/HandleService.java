package com.harvester.socialmediaharvester.service;

import java.time.Clock;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.exception.HandleAlreadyTrackedException;
import com.harvester.socialmediaharvester.exception.HandleNameOfAnotherAccountException;
import com.harvester.socialmediaharvester.exception.HandleNotFoundException;
import com.harvester.socialmediaharvester.exception.UnknownHandleNameException;
import com.harvester.socialmediaharvester.model.Brand;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.GrantableAccount;
import com.harvester.socialmediaharvester.model.Handle;
import com.harvester.socialmediaharvester.model.HandleInBrand;
import com.harvester.socialmediaharvester.model.HandleStatus;
import com.harvester.socialmediaharvester.repository.HandleListRepository;
import com.harvester.socialmediaharvester.repository.HandleRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Handles: added to a Brand by name, which the Platform resolves to its account id, so a typo never becomes a dead
 * Handle. Each account is one Handle in exactly one Brand. A removed Handle is no longer collected and is hidden,
 * but keeps its row and data; adding the account again brings it back.
 */
@Service
public class HandleService {

	private final HandleRepository handles;
	private final HandleListRepository handleLists;
	private final BrandService brands;
	private final PlatformRegistry platforms;
	private final CollectionScheduleService schedules;
	private final AuthorizationRevoker revoker;
	private final RateLimitService rateLimits;
	private final Clock clock;

	public HandleService(HandleRepository handles, HandleListRepository handleLists, BrandService brands,
			PlatformRegistry platforms, CollectionScheduleService schedules, AuthorizationRevoker revoker,
			RateLimitService rateLimits, Clock clock) {
		this.handles = handles;
		this.rateLimits = rateLimits;
		this.revoker = revoker;
		this.schedules = schedules;
		this.handleLists = handleLists;
		this.brands = brands;
		this.platforms = platforms;
		this.clock = clock;
	}

	/**
	 * Adds the account with this name on the Platform to the Brand. Fails with {@code BrandNotFoundException},
	 * {@code UnknownPlatformException}, {@code PlatformSwitchedOffException}, {@link UnknownHandleNameException},
	 * {@code PlatformRateLimitReachedException} when the Platform's Rate Limit has no room for the lookup or, when the
	 * account is already a Handle, {@link HandleAlreadyTrackedException}.
	 */
	public Mono<HandleInBrand> add(long brandId, String platformKey, String name) {
		String trimmedName = name.trim();
		return brands.find(brandId)
				.then(Mono.fromSupplier(() -> platforms.switchedOn(platformKey)))
				.flatMap(platform -> accountIdOf(platform, trimmedName))
				.flatMap(accountId -> handles.findByPlatformKeyAndPlatformAccountId(platformKey, accountId)
						.flatMap(existing -> addedAgain(existing, brandId, trimmedName))
						.switchIfEmpty(Mono.defer(() -> handles.save(new Handle(null, brandId, platformKey, accountId,
								trimmedName, HandleStatus.ACTIVE, clock.instant(), null)))))
				.flatMap(this::withSchedule)
				.flatMap(this::inBrand);
	}

	private Mono<Handle> addedAgain(Handle existing, long brandId, String name) {
		if (!existing.isRemoved()) {
			return brands.find(existing.brandId())
					.map(Brand::name)
					.flatMap(brandName -> Mono.error(new HandleAlreadyTrackedException(brandName)));
		}
		return handles.save(existing.addedAgain(brandId, name));
	}

	/**
	 * Fixes the Handle's name after the account was renamed on its Platform, keeping its history. The new name must
	 * resolve to the same account: fails with {@link UnknownHandleNameException} or
	 * {@link HandleNameOfAnotherAccountException} otherwise, and with {@link HandleNotFoundException}.
	 */
	public Mono<HandleInBrand> rename(long id, String name) {
		String trimmedName = name.trim();
		return find(id)
				.flatMap(handle -> Mono.fromSupplier(() -> platforms.switchedOn(handle.platformKey()))
						.flatMap(platform -> accountIdOf(platform, trimmedName)
								.filter(handle.platformAccountId()::equals)
								.switchIfEmpty(Mono.error(() -> new HandleNameOfAnotherAccountException(
										platform.displayName()))))
						.thenReturn(handle.withName(trimmedName)))
				.flatMap(handles::save)
				.flatMap(this::inBrand);
	}

	/**
	 * The Handle for an account an owner connected through a Connect Link of this Brand: a new Handle under that
	 * Brand, a removed one brought back under it, or the tracked one, which keeps its own Brand.
	 */
	public Mono<Handle> forConnectedAccount(long linkBrandId, String platformKey, GrantableAccount account) {
		return handles.findByPlatformKeyAndPlatformAccountId(platformKey, account.accountId())
				.flatMap(existing -> existing.isRemoved()
						? handles.save(existing.addedAgain(linkBrandId, account.name()))
						: Mono.just(existing))
				.switchIfEmpty(Mono.defer(() -> handles.save(new Handle(null, linkBrandId, platformKey,
						account.accountId(), account.name(), HandleStatus.ACTIVE, clock.instant(), null))))
				.flatMap(this::withSchedule);
	}

	/** A new Handle gets its Platform's default Collection Schedule; one added again keeps its own. */
	private Mono<Handle> withSchedule(Handle handle) {
		return schedules.giveDefault(handle).thenReturn(handle);
	}

	/** Fails with {@link HandleNotFoundException}. */
	public Mono<HandleInBrand> findOne(long id) {
		return find(id).flatMap(this::inBrand);
	}

	/**
	 * Stops collecting the Handle and hides it, and revokes its Authorization (ADR 0005), so the Platform's
	 * revocation rule applies; its other data stays. Fails with {@link HandleNotFoundException}.
	 */
	public Mono<Void> remove(long id) {
		return find(id).map(Handle::removed).flatMap(handles::save).then(revoker.revokeAllOfHandle(id));
	}

	/**
	 * Puts a Stopped Handle back into collection once its problem is fixed; its history was kept. An active Handle
	 * stays as it is. Fails with {@link HandleNotFoundException}.
	 */
	public Mono<HandleInBrand> restart(long id) {
		return find(id)
				.flatMap(handle -> handle.isStopped() ? handles.save(handle.restarted()) : Mono.just(handle))
				.flatMap(this::inBrand);
	}

	/** Every Handle not removed, by Brand, Platform and name. */
	public Flux<HandleInBrand> findAll() {
		return handleLists.findAll();
	}

	/** The Brand's Handles, not removed. Fails with {@code BrandNotFoundException}. */
	public Flux<HandleInBrand> findAllOfBrand(long brandId) {
		return brands.find(brandId).thenMany(handleLists.findAllOfBrand(brandId));
	}

	private Mono<Handle> find(long id) {
		return handles.findNotRemoved(id).switchIfEmpty(Mono.error(HandleNotFoundException::new));
	}

	private Mono<HandleInBrand> inBrand(Handle handle) {
		return handleLists.findInBrand(handle.id());
	}

	/** A person is waiting for the lookup, so it is charged like a Manual Run's calls. */
	private Mono<String> accountIdOf(Platform platform, String name) {
		return platform.lookUpAccountId(name, rateLimits.counterFor(platform, CollectionRunKind.MANUAL))
				.switchIfEmpty(Mono.error(() -> new UnknownHandleNameException(platform.displayName())));
	}
}
