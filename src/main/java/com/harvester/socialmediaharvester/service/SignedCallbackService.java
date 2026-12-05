package com.harvester.socialmediaharvester.service;

import java.net.URI;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.config.ConnectProperties;
import com.harvester.socialmediaharvester.exception.DataDeletionRequestNotFoundException;
import com.harvester.socialmediaharvester.exception.InvalidSignedRequestException;
import com.harvester.socialmediaharvester.model.DataDeletionRequest;
import com.harvester.socialmediaharvester.repository.AuthorizationRepository;
import com.harvester.socialmediaharvester.repository.DataDeletionRequestRepository;

import reactor.core.publisher.Mono;

/**
 * Meta's deauthorize and Data Deletion Request callbacks (ADR 0005, 0009): public, so each is honoured only when a
 * Platform's own Platform Login vouches for its signed request. The person it names loses every Active or Expired
 * Authorization they granted on those Platforms (Revoked, tokens wiped), and any token a Disconnect kept is wiped. A
 * Data Deletion Request is also recorded, with a confirmation code, for the next daily purge to delete the Private
 * Data fetched under the person's Authorizations.
 */
@Service
public class SignedCallbackService {

	private static final Logger log = LoggerFactory.getLogger(SignedCallbackService.class);
	private static final int CONFIRMATION_CODE_BYTES = 18;
	private static final String STATUS_PATH = "/data-deletion/";

	private final PlatformRegistry platforms;
	private final AuthorizationRepository authorizations;
	private final AuthorizationRevoker revoker;
	private final DataDeletionRequestRepository deletionRequests;
	private final ConnectProperties connect;
	private final Clock clock;
	private final SecureRandom random = new SecureRandom();

	public SignedCallbackService(PlatformRegistry platforms, AuthorizationRepository authorizations,
			AuthorizationRevoker revoker, DataDeletionRequestRepository deletionRequests, ConnectProperties connect,
			Clock clock) {
		this.platforms = platforms;
		this.authorizations = authorizations;
		this.revoker = revoker;
		this.deletionRequests = deletionRequests;
		this.connect = connect;
		this.clock = clock;
	}

	/** The person withdrew our app on the Platform: their Authorizations there become Revoked. */
	public Mono<Void> deauthorize(String signedRequest) {
		return verified(signedRequest)
				.flatMap(callback -> revokeEveryGrantOf(callback)
						.doOnSuccess(revoked -> log.info("Deauthorize callback for {}: {} Authorizations Revoked",
								callback.platformKeys(), revoked)))
				.then();
	}

	/**
	 * Meta asks on the person's behalf that we delete their data: the request is recorded with the Authorizations it
	 * covers, then those still Active or Expired become Revoked. Emits the request, whose confirmation code and
	 * {@link #statusPageOf status page} answer Meta.
	 */
	public Mono<DataDeletionRequest> requestDeletion(String signedRequest) {
		return verified(signedRequest)
				.flatMap(callback -> deletionRequests.record(newConfirmationCode(), callback.platformKeys(),
						callback.platformUserId(), clock.instant())
						.flatMap(request -> revokeEveryGrantOf(callback)
								.doOnSuccess(revoked -> log.info(
										"Data Deletion Request {} for {}: {} Authorizations Revoked",
										request.confirmationCode(), callback.platformKeys(), revoked))
								.thenReturn(request)));
	}

	/** The request answered with this confirmation code; fails with {@link DataDeletionRequestNotFoundException}. */
	public Mono<DataDeletionRequest> deletionRequest(String confirmationCode) {
		return deletionRequests.findByConfirmationCode(confirmationCode)
				.switchIfEmpty(Mono.error(DataDeletionRequestNotFoundException::new));
	}

	/** Where the person, or Meta, can follow the request's progress. */
	public URI statusPageOf(DataDeletionRequest request) {
		return URI.create(connect.publicUrl().replaceAll("/+$", "") + STATUS_PATH + request.confirmationCode());
	}

	private Mono<Long> revokeEveryGrantOf(SignedCallback callback) {
		return authorizations.findHoldingTokensGrantedBy(callback.platformUserId(), callback.platformKeys())
				.concatMap(authorization -> revoker.revoke(authorization).thenReturn(authorization))
				.count();
	}

	/**
	 * The person the request names and the Platforms whose Platform Login vouched for its signature; fails with
	 * {@link InvalidSignedRequestException} when none did.
	 */
	private Mono<SignedCallback> verified(String signedRequest) {
		return Mono.defer(() -> {
			List<Platform> withLogin = platforms.all().stream()
					.filter(platform -> platform.login().isPresent())
					.toList();
			Optional<String> user = withLogin.stream()
					.flatMap(platform -> userOf(platform, signedRequest).stream())
					.findFirst();
			if (user.isEmpty()) {
				return Mono.error(new InvalidSignedRequestException());
			}
			List<String> vouching = withLogin.stream()
					.filter(platform -> userOf(platform, signedRequest).equals(user))
					.map(Platform::key)
					.toList();
			return Mono.just(new SignedCallback(user.get(), vouching));
		});
	}

	private static Optional<String> userOf(Platform platform, String signedRequest) {
		return platform.login().flatMap(login -> login.signedCallbackUser(signedRequest));
	}

	private String newConfirmationCode() {
		byte[] bytes = new byte[CONFIRMATION_CODE_BYTES];
		random.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private record SignedCallback(String platformUserId, List<String> platformKeys) {
	}
}
