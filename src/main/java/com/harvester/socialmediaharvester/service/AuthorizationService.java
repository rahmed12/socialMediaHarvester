package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.harvester.socialmediaharvester.model.Authorization;
import com.harvester.socialmediaharvester.model.AuthorizationRecord;
import com.harvester.socialmediaharvester.model.AuthorizationState;
import com.harvester.socialmediaharvester.model.ConnectLink;
import com.harvester.socialmediaharvester.model.ConnectedAccount;
import com.harvester.socialmediaharvester.model.GrantableAccount;
import com.harvester.socialmediaharvester.model.Handle;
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

	private final AuthorizationRepository authorizations;
	private final AuthorizationListRepository authorizationLists;
	private final HandleService handles;
	private final TokenEncryptor encryptor;
	private final Clock clock;

	public AuthorizationService(AuthorizationRepository authorizations, AuthorizationListRepository authorizationLists,
			HandleService handles, TokenEncryptor encryptor, Clock clock) {
		this.authorizations = authorizations;
		this.authorizationLists = authorizationLists;
		this.handles = handles;
		this.encryptor = encryptor;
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
						tokens.accessTokenExpiresAt())))
				.flatMap(authorizations::save);
	}

	private static ConnectedAccount connected(GrantableAccount account, Handle handle, ConnectLink link) {
		return new ConnectedAccount(account, handle.id(), handle.brandId() != link.brandId());
	}

	/** The Handle's Authorizations, newest first. Fails with {@code HandleNotFoundException}. */
	public Flux<AuthorizationRecord> findAllOfHandle(long handleId) {
		return handles.findOne(handleId).thenMany(authorizationLists.findAllOfHandle(handleId));
	}
}
