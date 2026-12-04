package com.harvester.socialmediaharvester.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.harvester.socialmediaharvester.dto.AddHandleRequest;
import com.harvester.socialmediaharvester.dto.HandleNameRequest;
import com.harvester.socialmediaharvester.dto.HandleResponse;
import com.harvester.socialmediaharvester.dto.PlatformResponse;
import com.harvester.socialmediaharvester.model.HandleInBrand;
import com.harvester.socialmediaharvester.service.HandleService;
import com.harvester.socialmediaharvester.service.PlatformRegistry;

import jakarta.validation.Valid;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The Handles screen ({@code /api/handles}), a Brand's Handles tab ({@code /api/brands/{id}/handles}) and the
 * Platforms a Handle can be on. Every role reads; Operators and Admins restart a Stopped Handle; only Admins change
 * the rest (SecurityConfig).
 */
@RestController
public class HandleController {

	private final HandleService handles;
	private final PlatformRegistry platforms;

	public HandleController(HandleService handles, PlatformRegistry platforms) {
		this.handles = handles;
		this.platforms = platforms;
	}

	@GetMapping("/api/platforms")
	Flux<PlatformResponse> platforms() {
		return Flux.defer(() -> Flux.fromIterable(platforms.describeAll()))
				.map(platform -> new PlatformResponse(platform.key(), platform.name(), platform.enabled()));
	}

	@GetMapping("/api/handles")
	Flux<HandleResponse> list() {
		return handles.findAll().map(this::toResponse);
	}

	@GetMapping("/api/handles/{id}")
	Mono<HandleResponse> find(@PathVariable long id) {
		return handles.findOne(id).map(this::toResponse);
	}

	@GetMapping("/api/brands/{brandId}/handles")
	Flux<HandleResponse> listOfBrand(@PathVariable long brandId) {
		return handles.findAllOfBrand(brandId).map(this::toResponse);
	}

	@PostMapping("/api/brands/{brandId}/handles")
	@ResponseStatus(HttpStatus.CREATED)
	Mono<HandleResponse> add(@PathVariable long brandId, @Valid @RequestBody AddHandleRequest request) {
		return handles.add(brandId, request.platform(), request.name()).map(this::toResponse);
	}

	@PutMapping("/api/handles/{id}/name")
	Mono<HandleResponse> rename(@PathVariable long id, @Valid @RequestBody HandleNameRequest request) {
		return handles.rename(id, request.name()).map(this::toResponse);
	}

	@PostMapping("/api/handles/{id}/restart")
	Mono<HandleResponse> restart(@PathVariable long id) {
		return handles.restart(id).map(this::toResponse);
	}

	@DeleteMapping("/api/handles/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	Mono<Void> remove(@PathVariable long id) {
		return handles.remove(id);
	}

	private HandleResponse toResponse(HandleInBrand handle) {
		return new HandleResponse(handle.id(), handle.brandId(), handle.brandName(), handle.platformKey(),
				platforms.displayName(handle.platformKey()), handle.platformAccountId(), handle.name(), handle.status(),
				handle.authorized(), handle.authorization());
	}
}
