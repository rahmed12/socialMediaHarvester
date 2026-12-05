package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.client.PlatformLogin;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.model.Authorization;
import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.repository.AuthorizationRepository;
import com.harvester.socialmediaharvester.repository.HandleRepository;
import com.harvester.socialmediaharvester.security.TokenEncryptor;

import reactor.core.publisher.Mono;

/**
 * Makes Authorizations Revoked (ADR 0005), whoever ends them: an Admin's Disconnect, the removal of their Handle, or
 * the end of an Expired one's days. The tokens are wiped first, then the grant is withdrawn at the Platform through
 * its Platform Login. The Platform failing to answer leaves the Authorization Revoked and its tokens wiped: we no
 * longer hold anything to read with. The exception is an Admin's Disconnect on a Platform whose Platform Login keeps
 * the token (Meta): Revoked, the token kept sealed and the Platform asked nothing, until revoking it again wipes it.
 */
@Service
public class AuthorizationRevoker {

	private static final Logger log = LoggerFactory.getLogger(AuthorizationRevoker.class);

	private final AuthorizationRepository authorizations;
	private final HandleRepository handles;
	private final PlatformRegistry platforms;
	private final TokenEncryptor encryptor;
	private final Clock clock;

	public AuthorizationRevoker(AuthorizationRepository authorizations, HandleRepository handles,
			PlatformRegistry platforms, TokenEncryptor encryptor, Clock clock) {
		this.authorizations = authorizations;
		this.handles = handles;
		this.platforms = platforms;
		this.encryptor = encryptor;
		this.clock = clock;
	}

	/** Revokes the Handle's Authorizations still holding a token, Revoked ones that kept it included. */
	public Mono<Void> revokeAllOfHandle(long handleId) {
		return authorizations.findHoldingTokens(handleId).concatMap(this::revoke).then();
	}

	/**
	 * An Admin's Disconnect of this Active or Expired Authorization: Revoked, keeping the token sealed when its
	 * Platform Login keeps tokens on Disconnect, else as {@link #revoke}.
	 */
	public Mono<Void> disconnect(Authorization authorization) {
		return handles.findById(authorization.handleId())
				.flatMap(handle -> Mono.justOrEmpty(platforms.known(handle.platformKey()).login()))
				.filter(PlatformLogin::keepsTokenOnDisconnect)
				.flatMap(login -> authorizations.save(authorization.revokedKeepingTokensAt(clock.instant())))
				.doOnNext(revoked -> log.info("Authorization {} of Handle {} is Revoked; its token is kept sealed",
						revoked.id(), revoked.handleId()))
				.switchIfEmpty(Mono.defer(() -> revoke(authorization).then(Mono.empty())))
				.then();
	}

	/**
	 * Revokes this Active or Expired Authorization, or wipes the token a Revoked one kept: tokens wiped, then revoked
	 * at the Platform.
	 */
	public Mono<Void> revoke(Authorization authorization) {
		return Mono.fromCallable(() -> Optional.ofNullable(grantToken(authorization)))
				.flatMap(token -> authorizations.save(authorization.revokedAt(clock.instant()))
						.doOnNext(revoked -> log.info("Authorization {} of Handle {} is Revoked; its tokens are wiped",
								revoked.id(), revoked.handleId()))
						.then(Mono.justOrEmpty(token)))
				.flatMap(token -> withdrawAtPlatform(authorization, token));
	}

	/** The refresh token withdraws the whole grant; without one, the access token is all there is. */
	private Secret grantToken(Authorization authorization) {
		byte[] sealed = authorization.refreshToken() != null ? authorization.refreshToken()
				: authorization.accessToken();
		return sealed == null ? null : encryptor.decrypt(sealed);
	}

	private Mono<Void> withdrawAtPlatform(Authorization authorization, Secret token) {
		return handles.findById(authorization.handleId())
				.flatMap(handle -> Mono.justOrEmpty(platforms.known(handle.platformKey()).login()))
				.flatMap((PlatformLogin login) -> login.revoke(token))
				.onErrorResume(PlatformCallFailedException.class, failure -> {
					log.warn("Could not revoke Authorization {} of Handle {} at the Platform; it is Revoked here: {}",
							authorization.id(), authorization.handleId(), failure.getMessage());
					return Mono.empty();
				});
	}
}
