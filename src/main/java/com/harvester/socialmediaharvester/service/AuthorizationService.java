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
import com.harvester.socialmediaharvester.exception.AuthorizationRejectedException;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.model.Authorization;
import com.harvester.socialmediaharvester.model.AuthorizationRecord;
import com.harvester.socialmediaharvester.model.AuthorizationState;
import com.harvester.socialmediaharvester.model.ConnectLink;
import com.harvester.socialmediaharvester.model.ConnectedAccount;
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
 * Authorizations (ADR 0005): each grant is a new Active Authorization recording who granted it and when, with its
 * tokens encrypted. A new grant on a Handle makes its previous Active Authorization Replaced: tokens wiped, nothing
 * deleted.
 */
@Service
public class AuthorizationService {

	private static final Logger log = LoggerFactory.getLogger(AuthorizationService.class);

	private final AuthorizationRepository authorizations;
	private final AuthorizationListRepository authorizationLists;
	private final HandleService handles;
	private final TokenEncryptor encryptor;
	private final AuthorizationProperties settings;
	private final Clock clock;

	public AuthorizationService(AuthorizationRepository authorizations, AuthorizationListRepository authorizationLists,
			HandleService handles, TokenEncryptor encryptor, AuthorizationProperties settings, Clock clock) {
		this.authorizations = authorizations;
		this.authorizationLists = authorizationLists;
		this.handles = handles;
		this.encryptor = encryptor;
		this.settings = settings;
		this.clock = clock;
	}

	/**
	 * Makes each picked account an Authorized Handle under the grant; accounts not picked, or not in the grant,
	 * store nothing. An account not yet tracked becomes a Handle under the link's Brand; a tracked one keeps its
	 * Brand. All picks are saved together or not at all.
	 */
	@Transactional
	public Mono<List<ConnectedAccount>> grant(ConnectLink link, String platformKey, PlatformGrant grant,
			List<String> pickedAccountIds) {
		Instant now = clock.instant();
		return Flux.fromIterable(grant.accounts())
				.filter(account -> pickedAccountIds.contains(account.accountId()))
				.concatMap(account -> handles.forConnectedAccount(link.brandId(), platformKey, account)
						.flatMap(handle -> authorize(handle, link, grant, now)
								.thenReturn(connected(account, handle, link))))
				.collectList();
	}

	private Mono<Authorization> authorize(Handle handle, ConnectLink link, PlatformGrant grant, Instant now) {
		OwnerTokens tokens = grant.tokens();
		return authorizations.findActive(handle.id())
				.flatMap(previous -> authorizations.save(previous.replacedAt(now)))
				.then(Mono.fromCallable(() -> new Authorization(null, handle.id(), AuthorizationState.ACTIVE,
						grant.grantedBy().id(), grant.grantedBy().name(), now, null, link.id(),
						encryptor.encrypt(tokens.accessToken()),
						tokens.refreshToken() == null ? null : encryptor.encrypt(tokens.refreshToken()),
						tokens.accessTokenExpiresAt(), null)))
				.flatMap(authorizations::save);
	}

	private static ConnectedAccount connected(GrantableAccount account, Handle handle, ConnectLink link) {
		return new ConnectedAccount(account, handle.id(), handle.brandId() != link.brandId());
	}

	/**
	 * The owner's access a Collection Run of the Handle reads with, when it is an Authorized Handle on a Platform
	 * with a Platform Login: its access token, refreshed first when it expires within the set margin. Every run
	 * is the Authorization's health check: a refresh token the Platform refuses makes the Authorization Expired,
	 * and the run goes on with Public Data only (nothing here), as it does when the Platform can't be asked.
	 */
	public Mono<OwnerAccess> accessForRun(Handle handle, Platform platform) {
		return Mono.justOrEmpty(platform.login())
				.flatMap(login -> authorizations.findActive(handle.id())
						.flatMap(authorization -> needsRefresh(authorization) ? refresh(authorization, login)
								: Mono.fromCallable(() -> new OwnerAccess(authorization.id(),
										encryptor.decrypt(authorization.accessToken())))));
	}

	/**
	 * What the run's Harvest says about the owner's token: refused, the Authorization becomes Expired; used, its
	 * last verified time is stamped.
	 */
	public Mono<Void> afterRun(OwnerAccess access, Harvest harvest) {
		Instant now = clock.instant();
		return authorizations.findById(access.authorizationId())
				.filter(authorization -> authorization.state() == AuthorizationState.ACTIVE)
				.flatMap(authorization -> {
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

	private Mono<OwnerAccess> refresh(Authorization authorization, PlatformLogin login) {
		return Mono.fromCallable(() -> encryptor.decrypt(authorization.refreshToken()))
				.flatMap(login::refresh)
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
}
