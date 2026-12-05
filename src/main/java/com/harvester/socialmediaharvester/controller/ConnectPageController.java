package com.harvester.socialmediaharvester.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.server.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebSession;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.ISpringWebFluxTemplateEngine;

import com.harvester.socialmediaharvester.exception.ConnectLinkNotUsableException;
import com.harvester.socialmediaharvester.exception.MissingPermissionsException;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.exception.PlatformRateLimitReachedException;
import com.harvester.socialmediaharvester.exception.PlatformSwitchedOffException;
import com.harvester.socialmediaharvester.exception.UnknownPlatformException;
import com.harvester.socialmediaharvester.model.ConnectLink;
import com.harvester.socialmediaharvester.model.AuthorizedHandle;
import com.harvester.socialmediaharvester.model.PlatformGrant;
import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.service.ConnectService;
import com.harvester.socialmediaharvester.service.PlatformRegistry;

import reactor.core.publisher.Mono;

/**
 * The pages an account owner sees through a Connect Link, without signing in: one Connect option per Platform,
 * the Platform Login, then a pick of the accounts to connect. Between the steps the browser session holds the
 * Platform Login under way (its OAuth {@code state}) and then the grant waiting for the owner's pick.
 */
@Controller
public class ConnectPageController {

	private static final Logger log = LoggerFactory.getLogger(ConnectPageController.class);

	private static final String PENDING_PLATFORM_LOGIN =
			ConnectPageController.class.getName() + ".pendingPlatformLogin";
	private static final String PENDING_GRANT = ConnectPageController.class.getName() + ".pendingGrant";
	private static final String LINK_NOT_USABLE = "This Connect Link has expired or was cancelled. "
			+ "Ask the person who sent it for a new one.";
	private static final String NOT_MATCHED = "This sign-in does not belong to a Connect Link opened in this "
			+ "browser. Open your Connect Link again.";

	private final ConnectService connect;
	private final PlatformRegistry platforms;
	private final ISpringWebFluxTemplateEngine templates;
	private final SecureRandom random = new SecureRandom();

	public ConnectPageController(ConnectService connect, PlatformRegistry platforms,
			ISpringWebFluxTemplateEngine templates) {
		this.connect = connect;
		this.platforms = platforms;
		this.templates = templates;
	}

	/** The address an Admin sends the account owner. */
	static String pathOf(ConnectLink link) {
		return linkPath(link.token().reveal());
	}

	private static String linkPath(String linkToken) {
		return "/connect/" + linkToken;
	}

	private static String platformLoginPath(String linkToken, String platformKey) {
		return linkPath(linkToken) + "/" + platformKey;
	}

	@GetMapping("/connect/{linkToken}")
	Mono<ResponseEntity<String>> options(@PathVariable String linkToken, ServerWebExchange exchange) {
		return connect.offer(linkToken)
				.flatMap(offer -> page(exchange, HttpStatus.OK, "connect", Map.of(
						"brandName", offer.brandName(),
						"options", offer.platforms().stream()
								.map(platform -> new ConnectOption(platform.name(),
										platformLoginPath(linkToken, platform.key())))
								.toList())))
				.onErrorResume(failure -> problem(exchange, failure, null));
	}

	@PostMapping("/connect/{linkToken}/{platformKey}")
	Mono<ResponseEntity<String>> startPlatformLogin(@PathVariable String linkToken, @PathVariable String platformKey,
			ServerWebExchange exchange) {
		Secret state = newState();
		return connect.startPlatformLogin(linkToken, platformKey, state.reveal())
				.flatMap(consentPage -> exchange.getSession()
						.doOnNext(session -> {
							session.getAttributes().remove(PENDING_GRANT);
							session.getAttributes().put(PENDING_PLATFORM_LOGIN,
									new PendingPlatformLogin(new Secret(linkToken), platformKey, state));
						})
						.thenReturn(ResponseEntity.status(HttpStatus.SEE_OTHER).location(consentPage).<String>build()))
				.onErrorResume(failure -> problem(exchange, failure, null));
	}

	/** Where the Platform sends the owner back, with a code, or with {@code error} when they declined. */
	@GetMapping(ConnectService.CALLBACK_PATH + "{platformKey}")
	Mono<ResponseEntity<String>> finishPlatformLogin(@PathVariable String platformKey,
			@RequestParam(required = false) String code, @RequestParam(required = false) String state,
			@RequestParam(required = false) String error, ServerWebExchange exchange) {
		return exchange.getSession().flatMap(session -> {
			PendingPlatformLogin pending = session.getAttribute(PENDING_PLATFORM_LOGIN);
			if (pending == null || !pending.matches(platformKey, state)) {
				return problem(exchange, HttpStatus.BAD_REQUEST, NOT_MATCHED, List.of(), null);
			}
			session.getAttributes().remove(PENDING_PLATFORM_LOGIN);
			String linkToken = pending.linkToken().reveal();
			String retry = platformLoginPath(linkToken, platformKey);
			if (error != null || code == null) {
				return problem(exchange, HttpStatus.BAD_REQUEST, "You did not grant access, so nothing was connected.",
						List.of(), retry);
			}
			return connect.finishPlatformLogin(linkToken, platformKey, code)
					.flatMap(grant -> {
						session.getAttributes().put(PENDING_GRANT, new PendingGrant(pending.linkToken(), platformKey,
								grant));
						return page(exchange, HttpStatus.OK, "connect-accounts", Map.of(
								"platformName", platforms.displayName(platformKey),
								"grantedBy", grant.grantedBy().name(),
								"accounts", grant.accounts(),
								"action", retry + "/accounts"));
					})
					.onErrorResume(failure -> problem(exchange, failure, retry));
		});
	}

	/** The owner's pick: each picked account becomes an Authorization; the others store nothing. */
	@PostMapping("/connect/{linkToken}/{platformKey}/accounts")
	Mono<ResponseEntity<String>> connectAccounts(@PathVariable String linkToken, @PathVariable String platformKey,
			ServerWebExchange exchange) {
		return Mono.zip(exchange.getSession(), exchange.getFormData()).flatMap(sessionAndForm -> {
			WebSession session = sessionAndForm.getT1();
			MultiValueMap<String, String> form = sessionAndForm.getT2();
			PendingGrant pending = session.getAttribute(PENDING_GRANT);
			if (pending == null || !pending.matches(linkToken, platformKey)) {
				return problem(exchange, HttpStatus.BAD_REQUEST, NOT_MATCHED, List.of(), null);
			}
			List<String> picked = form.getOrDefault("account", List.of());
			return connect.connect(linkToken, platformKey, pending.grant(), picked)
					.doOnNext(connected -> session.getAttributes().remove(PENDING_GRANT))
					.flatMap(connected -> page(exchange, HttpStatus.OK, "connect-done", Map.of(
							"platformName", platforms.displayName(platformKey),
							"connected", connected.stream().map(AuthorizedHandle::account).toList(),
							"back", linkPath(linkToken))))
					.onErrorResume(failure -> problem(exchange, failure, null));
		});
	}

	private Mono<ResponseEntity<String>> problem(ServerWebExchange exchange, Throwable failure, String retry) {
		return switch (failure) {
			case ConnectLinkNotUsableException notUsable ->
				problem(exchange, HttpStatus.NOT_FOUND, LINK_NOT_USABLE, List.of(), null);
			case UnknownPlatformException unknown ->
				problem(exchange, HttpStatus.NOT_FOUND, "This Connect option does not exist.", List.of(), null);
			case PlatformSwitchedOffException switchedOff -> problem(exchange, HttpStatus.CONFLICT,
					switchedOff.platformName() + " cannot be connected at the moment.", List.of(), null);
			case MissingPermissionsException missing -> problem(exchange, HttpStatus.BAD_REQUEST,
					"Please grant these permissions, then try again:", missing.missingPermissions(), retry);
			case PlatformRateLimitReachedException limitReached -> problem(exchange, HttpStatus.SERVICE_UNAVAILABLE,
					limitReached.platformName() + " has reached its limit for today; please try again tomorrow.",
					List.of(), retry);
			case PlatformCallFailedException callFailed -> {
				log.warn("{} Platform Login failed", callFailed.platformName(), callFailed);
				yield problem(exchange, HttpStatus.BAD_GATEWAY,
						callFailed.platformName() + " did not answer as expected; try again later.", List.of(), retry);
			}
			default -> Mono.error(failure);
		};
	}

	private Mono<ResponseEntity<String>> problem(ServerWebExchange exchange, HttpStatus status, String message,
			List<String> missingPermissions, String retry) {
		Map<String, Object> variables = new HashMap<>();
		variables.put("message", message);
		variables.put("missingPermissions", missingPermissions);
		variables.put("retry", retry);
		return page(exchange, status, "connect-problem", variables);
	}

	private Mono<ResponseEntity<String>> page(ServerWebExchange exchange, HttpStatus status, String template,
			Map<String, Object> variables) {
		Mono<CsrfToken> token = exchange.getAttributeOrDefault(CsrfToken.class.getName(), Mono.empty());
		return token.map(Optional::of)
				.defaultIfEmpty(Optional.empty())
				.map(csrf -> {
					Context context = new Context(Locale.ENGLISH);
					context.setVariables(variables);
					context.setVariable("csrf", csrf.orElse(null));
					return ResponseEntity.status(status).contentType(MediaType.TEXT_HTML)
							.body(templates.process(template, context));
				});
	}

	private Secret newState() {
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		return new Secret(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
	}

	/** One "Connect" option on the link's page: the Platform's name and where its form posts. */
	record ConnectOption(String platformName, String action) {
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

		boolean matches(String postedLinkToken, String postedPlatformKey) {
			return linkToken.reveal().equals(postedLinkToken) && platformKey.equals(postedPlatformKey);
		}

		/** Leaves out the grant: it names the person who granted it and the accounts they manage. */
		@Override
		public String toString() {
			return "PendingGrant[linkToken=" + linkToken + ", platformKey=" + platformKey + "]";
		}
	}
}
