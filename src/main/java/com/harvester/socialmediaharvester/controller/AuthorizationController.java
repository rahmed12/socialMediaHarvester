package com.harvester.socialmediaharvester.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.AuthorizationResponse;
import com.harvester.socialmediaharvester.model.AuthorizationRecord;
import com.harvester.socialmediaharvester.service.AuthorizationService;
import com.harvester.socialmediaharvester.service.PlatformRegistry;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * A Handle's Authorization tab ({@code /api/handles/{id}/authorizations}), which every role reads, and the
 * Authorizations screen ({@code /api/authorizations}) with Disconnect and turning a Revoked Meta Authorization back on,
 * Admins only (SecurityConfig).
 */
@RestController
public class AuthorizationController {

	private final AuthorizationService authorizations;
	private final PlatformRegistry platforms;

	public AuthorizationController(AuthorizationService authorizations, PlatformRegistry platforms) {
		this.authorizations = authorizations;
		this.platforms = platforms;
	}

	@GetMapping("/api/handles/{handleId}/authorizations")
	Flux<AuthorizationResponse> listOfHandle(@PathVariable long handleId) {
		return authorizations.findAllOfHandle(handleId).map(this::toResponse);
	}

	@GetMapping("/api/authorizations")
	Flux<AuthorizationResponse> list() {
		return authorizations.findAll().map(this::toResponse);
	}

	@PostMapping("/api/authorizations/{id}/disconnection")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	Mono<Void> disconnect(@PathVariable long id) {
		return authorizations.disconnect(id);
	}

	@PostMapping("/api/authorizations/{id}/reactivation")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	Mono<Void> turnBackOn(@PathVariable long id) {
		return authorizations.turnBackOn(id);
	}

	private AuthorizationResponse toResponse(AuthorizationRecord authorization) {
		return new AuthorizationResponse(authorization.id(), authorization.handleId(), authorization.handleName(),
				authorization.brandId(), authorization.brandName(), authorization.platformKey(),
				platforms.displayName(authorization.platformKey()), authorization.state(),
				authorization.grantedByUserId(), authorization.grantedByName(), authorization.grantedAt(),
				authorization.endedAt(), authorization.lastVerifiedAt(), authorization.revokedAt(),
				authorizations.revokesAt(authorization), authorization.linkBrandName(),
				authorization.linkOfAnotherBrand(), authorization.canTurnBackOn());
	}
}
