package com.harvester.socialmediaharvester.controller;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebSession;

import com.harvester.socialmediaharvester.dto.ConnectAccountsRequest;
import com.harvester.socialmediaharvester.dto.ConnectOfferResponse;
import com.harvester.socialmediaharvester.dto.ConnectOfferResponse.ConnectOptionResponse;
import com.harvester.socialmediaharvester.dto.ConnectedAccountsResponse;
import com.harvester.socialmediaharvester.dto.ConsentPageResponse;
import com.harvester.socialmediaharvester.dto.GrantableAccountsResponse;
import com.harvester.socialmediaharvester.dto.GrantableAccountsResponse.GrantableAccountResponse;
import com.harvester.socialmediaharvester.exception.ApiProblems;
import com.harvester.socialmediaharvester.exception.ConnectLinkNotUsableException;
import com.harvester.socialmediaharvester.exception.MissingPermissionsException;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.exception.PlatformRateLimitReachedException;
import com.harvester.socialmediaharvester.exception.PlatformSwitchedOffException;
import com.harvester.socialmediaharvester.exception.UnknownPlatformException;
import com.harvester.socialmediaharvester.model.ConnectLink;
import com.harvester.socialmediaharvester.model.ConnectOffer;
import com.harvester.socialmediaharvester.model.PlatformGrant;
import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.service.ConnectService;
import com.harvester.socialmediaharvester.service.PlatformRegistry;

import jakarta.validation.Valid;
import reactor.core.publisher.Mono;

/**
 * An account owner's Connect screens, through a Connect Link without signing in. Between steps the browser session
 * holds the OAuth {@code state}, then the grant awaiting the owner's pick, or what went wrong at the Platform.
 */
@RestController
public class ConnectController {

	private static final Logger log = LoggerFactory.getLogger(ConnectController.class);

	/** The frontend's pages the callback redirects to; each asks the API at {@code /api} plus its path. */
	private static final String ACCOUNTS_PAGE = "/connect/accounts";
	private static final String PROBLEM_PAGE = "/connect/problem";

	private static final String PENDING_PLATFORM_LOGIN = ConnectController.class.getName() + ".pendingPlatformLogin";
	private static final String PENDING_GRANT = ConnectController.class.getName() + ".pendingGrant";
	private static final String PROBLEM = ConnectController.class.getName() + ".problem";
	private static final String MISSING_PERMISSIONS = "missingPermissions";
	private static final String RETRY = "retry";
	private static final String LINK_NOT_USABLE = "This Connect Link has expired or was cancelled. "
			+ "Ask the person who sent it for a new one.";
	private static final String NOT_MATCHED = "This sign-in does not belong to a Connect Link opened in this "
			+ "browser. Open your Connect Link again.";

	private final ConnectService connect;
	private final PlatformRegistry platforms;
	private final ApiProblems problems;
	private final SecureRandom random = new SecureRandom();

	public ConnectController(ConnectService connect, PlatformRegistry platforms, ApiProblems problems) {
		this.connect = connect;
		this.platforms = platforms;
		this.problems = problems;
	}

	/** The address an Admin sends the account owner: a page of the frontend. */
	static String pathOf(ConnectLink link) {
		return "/connect/" + link.token().reveal();
	}

	@GetMapping("/api/connect/{linkToken}")
	Mono<ResponseEntity<Object>> offer(@PathVariable String linkToken, ServerWebExchange exchange) {
		return connect.offer(linkToken)
				.map(offer -> ResponseEntity.ok().<Object>body(toResponse(offer)))
				.onErrorResume(failure -> answer(exchange, failure, null));
	}

	@PostMapping("/api/connect/{linkToken}/{platformKey}")
	Mono<ResponseEntity<Object>> startPlatformLogin(@PathVariable String linkToken, @PathVariable String platformKey,
			ServerWebExchange exchange) {
		Secret state = newState();
		return connect.startPlatformLogin(linkToken, platformKey, state.reveal())
				.flatMap(consentPage -> exchange.getSession()
						.doOnNext(session -> {
							session.getAttributes().remove(PENDING_GRANT);
							session.getAttributes().remove(PROBLEM);
							session.getAttributes().put(PENDING_PLATFORM_LOGIN,
									new PendingPlatformLogin(new Secret(linkToken), platformKey, state));
						})
						.thenReturn(ResponseEntity.ok().<Object>body(new ConsentPageResponse(consentPage.toString()))))
				.onErrorResume(failure -> answer(exchange, failure, null));
	}

	/**
	 * Where the Platform sends the owner back, with a code, or with {@code error} when they declined: on to the
	 * account pick, or to the page saying what went wrong.
	 */
	@GetMapping(ConnectService.CALLBACK_PATH + "{platformKey}")
	Mono<ResponseEntity<Void>> finishPlatformLogin(@PathVariable String platformKey,
			@RequestParam(required = false) String code, @RequestParam(required = false) String state,
			@RequestParam(required = false) String error, ServerWebExchange exchange) {
		return exchange.getSession().flatMap(session -> {
			PendingPlatformLogin pending = session.getAttribute(PENDING_PLATFORM_LOGIN);
			if (pending == null || !pending.matches(platformKey, state)) {
				return toProblemPage(session, new ConnectProblem(HttpStatus.BAD_REQUEST, NOT_MATCHED, List.of(), null));
			}
			session.getAttributes().remove(PENDING_PLATFORM_LOGIN);
			Retry retry = new Retry(pending.linkToken(), platformKey);
			if (error != null || code == null) {
				return toProblemPage(session, new ConnectProblem(HttpStatus.BAD_REQUEST,
						"You did not grant access, so nothing was connected.", List.of(), retry));
			}
			return connect.finishPlatformLogin(pending.linkToken().reveal(), platformKey, code)
					.map(grant -> {
						session.getAttributes().put(PENDING_GRANT,
								new PendingGrant(pending.linkToken(), platformKey, grant));
						return redirectTo(ACCOUNTS_PAGE);
					})
					.onErrorResume(failure -> problemOf(failure, retry)
							.flatMap(problem -> toProblemPage(session, problem)));
		});
	}

	/** What went wrong when the Platform sent the owner back. */
	@GetMapping("/api" + PROBLEM_PAGE)
	Mono<ResponseEntity<Object>> problem(ServerWebExchange exchange) {
		return exchange.getSession().map(session -> {
			ConnectProblem problem = session.getAttribute(PROBLEM);
			return answer(exchange, problem != null ? problem : notMatched());
		});
	}

	/** The accounts of the finished Platform Login, for the owner to pick from. */
	@GetMapping("/api" + ACCOUNTS_PAGE)
	Mono<ResponseEntity<Object>> grantableAccounts(ServerWebExchange exchange) {
		return exchange.getSession().map(session -> {
			PendingGrant pending = session.getAttribute(PENDING_GRANT);
			if (pending == null) {
				return answer(exchange, notMatched());
			}
			PlatformGrant grant = pending.grant();
			return ResponseEntity.ok().body(new GrantableAccountsResponse(platforms.displayName(pending.platformKey()),
					grant.grantedBy().name(), grant.accounts().stream()
							.map(account -> new GrantableAccountResponse(account.accountId(), account.name()))
							.toList()));
		});
	}

	/** The owner's pick: each picked account becomes an Authorization; the others store nothing. */
	@PostMapping("/api" + ACCOUNTS_PAGE)
	Mono<ResponseEntity<Object>> connectAccounts(@Valid @RequestBody ConnectAccountsRequest picked,
			ServerWebExchange exchange) {
		return exchange.getSession().flatMap(session -> {
			PendingGrant pending = session.getAttribute(PENDING_GRANT);
			if (pending == null) {
				return Mono.just(answer(exchange, notMatched()));
			}
			String linkToken = pending.linkToken().reveal();
			return connect.connect(linkToken, pending.platformKey(), pending.grant(), picked.accountIds())
					.doOnNext(connected -> session.getAttributes().remove(PENDING_GRANT))
					.map(connected -> ResponseEntity.ok().<Object>body(new ConnectedAccountsResponse(
							platforms.displayName(pending.platformKey()),
							connected.stream().map(handle -> handle.account().name()).toList(), linkToken)))
					.onErrorResume(failure -> answer(exchange, failure, null));
		});
	}

	private static ConnectOfferResponse toResponse(ConnectOffer offer) {
		return new ConnectOfferResponse(offer.brandName(), offer.platforms().stream()
				.map(platform -> new ConnectOptionResponse(platform.key(), platform.name()))
				.toList());
	}

	private Mono<ResponseEntity<Object>> answer(ServerWebExchange exchange, Throwable failure, Retry retry) {
		return problemOf(failure, retry).map(problem -> answer(exchange, problem));
	}

	private ResponseEntity<Object> answer(ServerWebExchange exchange, ConnectProblem problem) {
		ProblemDetail body = problems.build(problem.status(), problem.message(), exchange);
		body.setProperty(MISSING_PERMISSIONS, problem.missingPermissions());
		if (problem.retry() != null) {
			body.setProperty(RETRY, Map.of("linkToken", problem.retry().linkToken().reveal(),
					"platformKey", problem.retry().platformKey()));
		}
		return ResponseEntity.status(problem.status()).body(body);
	}

	private static Mono<ResponseEntity<Void>> toProblemPage(WebSession session, ConnectProblem problem) {
		session.getAttributes().remove(PENDING_GRANT);
		session.getAttributes().put(PROBLEM, problem);
		return Mono.just(redirectTo(PROBLEM_PAGE));
	}

	private static ResponseEntity<Void> redirectTo(String page) {
		return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(page)).build();
	}

	private static ConnectProblem notMatched() {
		return new ConnectProblem(HttpStatus.BAD_REQUEST, NOT_MATCHED, List.of(), null);
	}

	/** The owner's wording for a failure of a Connect step; any other failure stays an error. */
	private static Mono<ConnectProblem> problemOf(Throwable failure, Retry retry) {
		return switch (failure) {
			case ConnectLinkNotUsableException notUsable -> Mono.just(
					new ConnectProblem(HttpStatus.NOT_FOUND, LINK_NOT_USABLE, List.of(), null));
			case UnknownPlatformException unknown -> Mono.just(new ConnectProblem(HttpStatus.NOT_FOUND,
					"This Connect option does not exist.", List.of(), null));
			case PlatformSwitchedOffException switchedOff -> Mono.just(new ConnectProblem(HttpStatus.CONFLICT,
					switchedOff.platformName() + " cannot be connected at the moment.", List.of(), null));
			case MissingPermissionsException missing -> Mono.just(new ConnectProblem(HttpStatus.BAD_REQUEST,
					"Please grant these permissions, then try again:", missing.missingPermissions(), retry));
			case PlatformRateLimitReachedException limitReached -> Mono.just(new ConnectProblem(
					HttpStatus.SERVICE_UNAVAILABLE,
					limitReached.platformName() + " has reached its limit for today; please try again tomorrow.",
					List.of(), retry));
			case PlatformCallFailedException callFailed -> {
				log.warn("{} Platform Login failed", callFailed.platformName(), callFailed);
				yield Mono.just(new ConnectProblem(HttpStatus.BAD_GATEWAY,
						callFailed.platformName() + " did not answer as expected; try again later.", List.of(), retry));
			}
			default -> Mono.error(failure);
		};
	}

	private Secret newState() {
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		return new Secret(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
	}

	/** What the owner is told went wrong, and the Platform Login they may start again, if any. */
	record ConnectProblem(HttpStatus status, String message, List<String> missingPermissions, Retry retry) {
	}

	/** The Platform Login to start again. The link's token is a bearer value, held as {@link Secret}. */
	record Retry(Secret linkToken, String platformKey) {
	}

	/**
	 * A Platform Login under way: the link it started from and the OAuth {@code state} it must come back with. Both
	 * are bearer values, held as {@link Secret} so the session never prints them.
	 */
	record PendingPlatformLogin(Secret linkToken, String platformKey, Secret state) {

		boolean matches(String returnedPlatformKey, String returnedState) {
			return platformKey.equals(returnedPlatformKey) && returnedState != null && MessageDigest.isEqual(
					state.reveal().getBytes(StandardCharsets.UTF_8), returnedState.getBytes(StandardCharsets.UTF_8));
		}
	}

	/** A finished Platform Login waiting for the owner to pick accounts. */
	record PendingGrant(Secret linkToken, String platformKey, PlatformGrant grant) {

		/** Leaves out the grant: it names the person who granted it and the accounts they manage. */
		@Override
		public String toString() {
			return "PendingGrant[linkToken=" + linkToken + ", platformKey=" + platformKey + "]";
		}
	}
}
