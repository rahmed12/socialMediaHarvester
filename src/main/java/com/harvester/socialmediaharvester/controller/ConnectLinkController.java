package com.harvester.socialmediaharvester.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.ConnectLinkResponse;
import com.harvester.socialmediaharvester.model.ConnectLink;
import com.harvester.socialmediaharvester.model.ConnectLinkOfBrand;
import com.harvester.socialmediaharvester.service.ConnectLinkService;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * A Brand's Connect Links tab ({@code /api/brands/{id}/connect-links}) and every Brand's Connect Links on the
 * Authorizations & Connect Links screen ({@code /api/connect-links}); Admins only (SecurityConfig).
 */
@RestController
public class ConnectLinkController {

	private final ConnectLinkService links;

	public ConnectLinkController(ConnectLinkService links) {
		this.links = links;
	}

	@GetMapping("/api/brands/{brandId}/connect-links")
	Flux<ConnectLinkResponse> listOfBrand(@PathVariable long brandId) {
		return links.findAllOfBrand(brandId).map(this::toResponse);
	}

	@GetMapping("/api/connect-links")
	Flux<ConnectLinkResponse> list() {
		return links.findAll().map(this::toResponse);
	}

	@PostMapping("/api/brands/{brandId}/connect-links")
	@ResponseStatus(HttpStatus.CREATED)
	Mono<ConnectLinkResponse> create(@PathVariable long brandId) {
		return links.create(brandId).map(this::toResponse);
	}

	@DeleteMapping("/api/connect-links/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	Mono<Void> cancel(@PathVariable long id) {
		return links.cancel(id);
	}

	private ConnectLinkResponse toResponse(ConnectLinkOfBrand linkOfBrand) {
		ConnectLink link = linkOfBrand.link();
		return new ConnectLinkResponse(link.id(), link.brandId(), linkOfBrand.brandName(),
				ConnectPageController.pathOf(link), link.createdAt(), link.expiresAt(), links.stateOf(link));
	}
}
