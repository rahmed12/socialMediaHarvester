package com.harvester.socialmediaharvester.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.AuthorizationResponse;
import com.harvester.socialmediaharvester.model.AuthorizationRecord;
import com.harvester.socialmediaharvester.service.AuthorizationService;

import reactor.core.publisher.Flux;

/** A Handle's Authorization tab ({@code /api/handles/{id}/authorizations}): every role reads (SecurityConfig). */
@RestController
public class AuthorizationController {

	private final AuthorizationService authorizations;

	public AuthorizationController(AuthorizationService authorizations) {
		this.authorizations = authorizations;
	}

	@GetMapping("/api/handles/{handleId}/authorizations")
	Flux<AuthorizationResponse> listOfHandle(@PathVariable long handleId) {
		return authorizations.findAllOfHandle(handleId).map(AuthorizationController::toResponse);
	}

	private static AuthorizationResponse toResponse(AuthorizationRecord authorization) {
		return new AuthorizationResponse(authorization.id(), authorization.state(), authorization.grantedByUserId(),
				authorization.grantedByName(), authorization.grantedAt(), authorization.endedAt(),
				authorization.lastVerifiedAt(), authorization.linkBrandName(), authorization.linkOfAnotherBrand());
	}
}
