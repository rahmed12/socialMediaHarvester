package com.harvester.socialmediaharvester.controller;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;

import com.harvester.socialmediaharvester.dto.AuthorizedHandlesResponse;
import com.harvester.socialmediaharvester.dto.ConnectAccountsRequest;
import com.harvester.socialmediaharvester.dto.ConnectOfferResponse;
import com.harvester.socialmediaharvester.dto.ConnectOfferResponse.ConnectOptionResponse;
import com.harvester.socialmediaharvester.dto.ConsentPageResponse;
import com.harvester.socialmediaharvester.dto.GrantableAccountsResponse;
import com.harvester.socialmediaharvester.dto.GrantableAccountsResponse.GrantableAccountResponse;
import com.harvester.socialmediaharvester.model.AuthorizedHandles;
import com.harvester.socialmediaharvester.model.ConnectLink;
import com.harvester.socialmediaharvester.model.ConnectOffer;
import com.harvester.socialmediaharvester.model.GrantAwaitingPick;
import com.harvester.socialmediaharvester.service.ConnectService;
import com.harvester.socialmediaharvester.service.ConnectSession;
import com.harvester.socialmediaharvester.service.ConnectSessionService;
import com.harvester.socialmediaharvester.service.ConnectSessionService.Outcome;

import jakarta.validation.Valid;
import reactor.core.publisher.Mono;

/**
 * An account owner's Connect screens, through a Connect Link without signing in. The browser session carries each
 * step to the next ({@link ConnectSessionService}).
 */
@RestController
public class ConnectController {

	/** The frontend's pages the callback redirects to; each asks the API at {@code /api} plus its path. */
	public static final String ACCOUNTS_PAGE = "/connect/accounts";
	public static final String PROBLEM_PAGE = "/connect/problem";

	private final ConnectService connect;
	private final ConnectSessionService sessions;

	public ConnectController(ConnectService connect, ConnectSessionService sessions) {
		this.connect = connect;
		this.sessions = sessions;
	}

	/** The address an Admin sends the account owner: a page of the frontend. */
	static String pathOf(ConnectLink link) {
		return "/connect/" + link.token().reveal();
	}

	@GetMapping("/api/connect/{linkToken}")
	Mono<ConnectOfferResponse> offer(@PathVariable String linkToken) {
		return connect.offer(linkToken).map(ConnectController::toResponse);
	}

	@PostMapping("/api/connect/{linkToken}/{platformKey}")
	Mono<ConsentPageResponse> startPlatformLogin(@PathVariable String linkToken, @PathVariable String platformKey,
			ServerWebExchange exchange) {
		return connectSession(exchange)
				.flatMap(session -> sessions.startPlatformLogin(session, linkToken, platformKey))
				.map(consentPage -> new ConsentPageResponse(consentPage.toString()));
	}

	/**
	 * Where the Platform sends the owner back, with a code, or with {@code error} when they declined: on to the
	 * account pick, or to the page saying what went wrong.
	 */
	@GetMapping(ConnectService.CALLBACK_PATH + "{platformKey}")
	Mono<ResponseEntity<Void>> finishPlatformLogin(@PathVariable String platformKey,
			@RequestParam(required = false) String code, @RequestParam(required = false) String state,
			@RequestParam(required = false) String error, ServerWebExchange exchange) {
		return connectSession(exchange)
				.flatMap(session -> sessions.finishPlatformLogin(session, platformKey, code, state, error))
				.map(outcome -> redirectTo(outcome == Outcome.PICK_ACCOUNTS ? ACCOUNTS_PAGE : PROBLEM_PAGE));
	}

	/** What went wrong when the Platform sent the owner back: always a problem. */
	@GetMapping("/api" + PROBLEM_PAGE)
	Mono<Void> problem(ServerWebExchange exchange) {
		return connectSession(exchange).flatMap(sessions::problem);
	}

	/** The accounts of the finished Platform Login, for the owner to pick from. */
	@GetMapping("/api" + ACCOUNTS_PAGE)
	Mono<GrantableAccountsResponse> grantableAccounts(ServerWebExchange exchange) {
		return connectSession(exchange).flatMap(sessions::grantAwaitingPick).map(ConnectController::toResponse);
	}

	/**
	 * The owner's pick: each picked account becomes an Authorization; the others store nothing. The answer is all the
	 * frontend shows of what was connected; nothing keeps it for a reload.
	 */
	@PostMapping("/api" + ACCOUNTS_PAGE)
	Mono<AuthorizedHandlesResponse> connectAccounts(@Valid @RequestBody ConnectAccountsRequest picked,
			ServerWebExchange exchange) {
		return connectSession(exchange)
				.flatMap(session -> sessions.connect(session, picked.accountIds()))
				.map(ConnectController::toResponse);
	}

	private static Mono<ConnectSession> connectSession(ServerWebExchange exchange) {
		return exchange.getSession().map(session -> new ConnectSession(session.getAttributes()));
	}

	private static ConnectOfferResponse toResponse(ConnectOffer offer) {
		return new ConnectOfferResponse(offer.brandName(), offer.platforms().stream()
				.map(platform -> new ConnectOptionResponse(platform.key(), platform.name()))
				.toList());
	}

	private static GrantableAccountsResponse toResponse(GrantAwaitingPick pick) {
		return new GrantableAccountsResponse(pick.platformName(), pick.grant().grantedBy().name(),
				pick.grant().accounts().stream()
						.map(account -> new GrantableAccountResponse(account.accountId(), account.name()))
						.toList());
	}

	private static AuthorizedHandlesResponse toResponse(AuthorizedHandles authorized) {
		return new AuthorizedHandlesResponse(authorized.platformName(), authorized.accountNames());
	}

	private static ResponseEntity<Void> redirectTo(String page) {
		return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(page)).build();
	}
}
