package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.PlatformLogin;
import com.harvester.socialmediaharvester.config.AuthorizationProperties;
import com.harvester.socialmediaharvester.exception.AuthorizationEndedException;
import com.harvester.socialmediaharvester.exception.AuthorizationNotFoundException;
import com.harvester.socialmediaharvester.exception.AuthorizationNotTurnedBackOnException;
import com.harvester.socialmediaharvester.exception.AuthorizationNotTurnedBackOnException.Reason;
import com.harvester.socialmediaharvester.exception.AuthorizationRejectedException;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.model.Authorization;
import com.harvester.socialmediaharvester.model.AuthorizationRecord;
import com.harvester.socialmediaharvester.model.AuthorizationState;
import com.harvester.socialmediaharvester.model.ConnectLink;
import com.harvester.socialmediaharvester.model.AuthorizedHandle;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.GrantableAccount;
import com.harvester.socialmediaharvester.model.Handle;
import com.harvester.socialmediaharvester.model.Harvest;
import com.harvester.socialmediaharvester.model.OwnerAccess;
import com.harvester.socialmediaharvester.model.OwnerTokens;
import com.harvester.socialmediaharvester.model.PlatformGrant;
import com.harvester.socialmediaharvester.repository.AuthorizationListRepository;
import com.harvester.socialmediaharvester.repository.AuthorizationRepository;
import com.harvester.socialmediaharvester.security.TokenEncryptor;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Authorizations (ADR 0005): each grant is a new Active Authorization, tokens encrypted, recording who granted it.
 * A new grant makes the Handle's previous one Replaced (tokens wiped); Disconnect and Meta's kept token: ADR 0005.
 */
@Service
public class AuthorizationService {

	private static final Logger log = LoggerFactory.getLogger(AuthorizationService.class);

	private final AuthorizationRepository authorizations;
	private final AuthorizationListRepository authorizationLists;
	private final HandleService handles;
	private final AuthorizationRevoker revoker;
	private final PlatformRegistry platforms;
	private final RateLimitService rateLimits;
	private final TokenEncryptor encryptor;
	private final AuthorizationProperties settings;
	private final Clock clock;

	public AuthorizationService(AuthorizationRepository authorizations, AuthorizationListRepository authorizationLists,
			HandleService handles, AuthorizationRevoker revoker, PlatformRegistry platforms,
			RateLimitService rateLimits, TokenEncryptor encryptor, AuthorizationProperties settings, Clock clock) {
		this.authorizations = authorizations;
		this.revoker = revoker;
		this.platforms = platforms;
		this.rateLimits = rateLimits;
		this.authorizationLists = authorizationLists;
		this.handles = handles;
		this.encryptor = encryptor;
		this.settings = settings;
		this.clock = clock;
	}

	/**
	 * Makes each picked account in the grant an Authorized Handle, all saved together or not at all.
	 * An untracked account becomes a Handle under the link's Brand; a tracked one keeps its Brand.
	 */
	@Transactional
	public Mono<List<AuthorizedHandle>> grant(ConnectLink link, String platformKey, PlatformGrant grant,
			List<String> pickedAccountIds) {
		return Mono.fromSupplier(clock::instant)
				.flatMap(now -> Flux.fromIterable(grant.accounts())
						.filter(account -> pickedAccountIds.contains(account.accountId()))
						.concatMap(account -> handles.forGrantedAccount(link.brandId(), platformKey, account)
								.flatMap(handle -> authorize(handle, link, grant, grant.tokensFor(account), now)
										.thenReturn(connected(account, handle, link))))
						.collectList());
	}

	private Mono<Authorization> authorize(Handle handle, ConnectLink link, PlatformGrant grant, OwnerTokens tokens,
			Instant now) {
		return authorizations.findHoldingTokens(handle.id())
				.concatMap(previous -> authorizations.save(previous.isLive() ? previous.replacedAt(now)
						: previous.revokedAt(now)))
				.then(Mono.fromCallable(() -> new Authorization(null, handle.id(), AuthorizationState.ACTIVE,
						grant.grantedBy().id(), grant.grantedBy().name(), now, null, link.id(),
						encryptor.encrypt(tokens.accessToken()),
						tokens.refreshToken() == null ? null : encryptor.encrypt(tokens.refreshToken()),
						tokens.accessTokenExpiresAt(), null, null)))
				.flatMap(authorizations::save);
	}

	private static AuthorizedHandle connected(GrantableAccount account, Handle handle, ConnectLink link) {
		return new AuthorizedHandle(account, handle.id(), handle.brandId() != link.brandId());
	}

	/**
	 * The owner's access token a run of the Handle reads with, refreshed first when it expires within the set margin.
	 * Each run is the health check: a refused refresh token makes it Expired, and then the run reads Public Data only.
	 */
	public Mono<OwnerAccess> accessForRun(Handle handle, Platform platform) {
		return Mono.justOrEmpty(platform.platformLogin())
				.flatMap(platformLogin -> authorizations.findActive(handle.id())
						.flatMap(authorization -> needsRefresh(authorization) ? refresh(authorization, platformLogin)
								: Mono.fromCallable(() -> new OwnerAccess(authorization.id(),
										encryptor.decrypt(authorization.accessToken())))));
	}

	/**
	 * What the run's Harvest says about the owner's token: refused, the Authorization becomes Expired; used, its
	 * last verified time is stamped.
	 */
	public Mono<Void> afterRun(OwnerAccess access, Harvest harvest) {
		return authorizations.findById(access.authorizationId())
				.filter(authorization -> authorization.state() == AuthorizationState.ACTIVE)
				.flatMap(authorization -> {
					Instant now = clock.instant();
					if (harvest.ownerTokenRejected()) {
						return expire(authorization, now);
					}
					return harvest.ownerTokenUsed() ? authorizations.save(authorization.verifiedAt(now))
							: Mono.just(authorization);
				})
				.then();
	}

	private boolean needsRefresh(Authorization authorization) {
		Instant expiresAt = authorization.accessTokenExpiresAt();
		return authorization.refreshToken() != null && (expiresAt == null
				|| !expiresAt.isAfter(clock.instant().plus(settings.refreshMargin())));
	}

	private Mono<OwnerAccess> refresh(Authorization authorization, PlatformLogin platformLogin) {
		return Mono.fromCallable(() -> encryptor.decrypt(authorization.refreshToken()))
				.flatMap(platformLogin::refresh)
				.flatMap(tokens -> Mono.fromCallable(() -> authorization.refreshedAt(clock.instant(),
						encryptor.encrypt(tokens.accessToken()), tokens.accessTokenExpiresAt()))
						.flatMap(authorizations::save)
						.map(saved -> new OwnerAccess(saved.id(), tokens.accessToken())))
				.onErrorResume(AuthorizationRejectedException.class,
						rejected -> expire(authorization, clock.instant()).then(Mono.empty()))
				.onErrorResume(PlatformCallFailedException.class, failure -> {
					log.warn("Could not refresh Authorization {} of Handle {}, so this run reads Public Data only: {}",
							authorization.id(), authorization.handleId(), failure.getMessage());
					return Mono.empty();
				});
	}

	private Mono<Authorization> expire(Authorization authorization, Instant now) {
		log.warn("Authorization {} of Handle {} is Expired: the Platform no longer accepts its tokens",
				authorization.id(), authorization.handleId());
		return authorizations.save(authorization.expiredAt(now));
	}

	/** The Handle's Authorizations, newest first. Fails with {@code HandleNotFoundException}. */
	public Flux<AuthorizationRecord> findAllOfHandle(long handleId) {
		return handles.findOne(handleId).thenMany(authorizationLists.findAllOfHandle(handleId));
	}

	/** Every Authorization, newest first, for the Authorizations & Connect Links screen. */
	public Flux<AuthorizationRecord> findAll() {
		return authorizationLists.findAll();
	}

	/** Every Expired Authorization, the longest Expired first. */
	public Flux<AuthorizationRecord> findExpired() {
		return authorizationLists.findExpired();
	}

	/**
	 * When an Expired Authorization becomes Revoked unless it is reconnected first: its Platform's set number of days
	 * after it expired. {@code null} for any other state.
	 */
	public Instant revokesAt(AuthorizationRecord authorization) {
		if (authorization.state() != AuthorizationState.EXPIRED) {
			return null;
		}
		return authorization.endedAt()
				.plus(platforms.known(authorization.platformKey()).retention().expiredRevokedAge());
	}

	/**
	 * An Admin's Disconnect: the Authorization turns Revoked, tokens wiped and revoked at its Platform.
	 * On Meta the token is kept sealed and Meta asked nothing (ADR 0005); fails once it is Revoked or Replaced.
	 */
	public Mono<Void> disconnect(long id) {
		return authorizations.findById(id)
				.switchIfEmpty(Mono.error(() -> new AuthorizationNotFoundException(id)))
				.filter(Authorization::isLive)
				.switchIfEmpty(Mono.error(() -> new AuthorizationEndedException(id)))
				.flatMap(revoker::disconnect);
	}

	/**
	 * Turns a Revoked Authorization with a kept token back on once one cheap call, charged as a Manual Run's, passes.
	 * Fails with {@link AuthorizationNotTurnedBackOnException}: no kept token, a newer Authorization or refused token.
	 */
	public Mono<Void> turnBackOn(long id) {
		return authorizations.findById(id)
				.switchIfEmpty(Mono.error(() -> new AuthorizationNotFoundException(id)))
				.filter(Authorization::canTurnBackOn)
				.switchIfEmpty(Mono.error(() -> new AuthorizationNotTurnedBackOnException(id, Reason.NO_KEPT_TOKEN)))
				.flatMap(revoked -> authorizations.hasNewer(revoked.handleId(), revoked.id())
						.filter(newer -> !newer)
						.switchIfEmpty(Mono.error(
								() -> new AuthorizationNotTurnedBackOnException(id, Reason.NEWER_AUTHORIZATION)))
						.then(handles.findOne(revoked.handleId()))
						.flatMap(handle -> Mono.fromCallable(() -> platforms.switchedOn(handle.platformKey())))
						.flatMap(platform -> Mono.justOrEmpty(platform.platformLogin())
								.filter(PlatformLogin::keepsTokenOnDisconnect)
								.switchIfEmpty(Mono.error(
										() -> new AuthorizationNotTurnedBackOnException(id, Reason.NO_KEPT_TOKEN)))
								.flatMap(kept -> Mono.fromCallable(() -> encryptor.decrypt(revoked.accessToken()))
										.flatMap(token -> kept.stillAccepts(token,
												rateLimits.counterFor(platform, CollectionRunKind.MANUAL)))))
						.filter(accepted -> accepted)
						.switchIfEmpty(Mono.error(
								() -> new AuthorizationNotTurnedBackOnException(id, Reason.TOKEN_NOT_ACCEPTED)))
						.flatMap(accepted -> authorizations.save(revoked.turnedBackOnAt(clock.instant()))))
				.doOnNext(active -> log.info("Authorization {} of Handle {} is turned back on", active.id(),
						active.handleId()))
				.then();
	}

	/**
	 * Makes Revoked every Expired Authorization not reconnected within its Platform's {@code expired-revoked-days}.
	 * This meets the Platform's deletion deadline (ADR 0005); gives how many became Revoked.
	 */
	public Mono<Long> revokeLongExpired() {
		return Mono.fromSupplier(clock::instant)
				.flatMapMany(now -> Flux.fromIterable(platforms.all())
						.concatMap(platform -> authorizations.findExpiredOfPlatform(platform.key(),
								now.minus(platform.retention().expiredRevokedAge()))))
				.concatMap(authorization -> revoker.revoke(authorization).thenReturn(authorization))
				.count();
	}
}
