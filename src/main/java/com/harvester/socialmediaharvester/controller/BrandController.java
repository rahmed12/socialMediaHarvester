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

import com.harvester.socialmediaharvester.dto.BrandNameRequest;
import com.harvester.socialmediaharvester.dto.BrandResponse;
import com.harvester.socialmediaharvester.dto.BrandSummaryResponse;
import com.harvester.socialmediaharvester.dto.BrandSummaryResponse.PlatformHandles;
import com.harvester.socialmediaharvester.model.Brand;
import com.harvester.socialmediaharvester.model.BrandOverview;
import com.harvester.socialmediaharvester.model.BrandPlatformCount;
import com.harvester.socialmediaharvester.service.BrandService;
import com.harvester.socialmediaharvester.service.PlatformRegistry;

import jakarta.validation.Valid;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** {@code /api/brands}: every role reads; only Admins change (SecurityConfig). */
@RestController
public class BrandController {

	private final BrandService brands;
	private final PlatformRegistry platforms;

	public BrandController(BrandService brands, PlatformRegistry platforms) {
		this.brands = brands;
		this.platforms = platforms;
	}

	@GetMapping("/api/brands")
	Flux<BrandSummaryResponse> list() {
		return brands.overview().map(this::toSummary);
	}

	@GetMapping("/api/brands/{id}")
	Mono<BrandResponse> find(@PathVariable long id) {
		return brands.find(id).map(BrandController::toResponse);
	}

	@PostMapping("/api/brands")
	@ResponseStatus(HttpStatus.CREATED)
	Mono<BrandResponse> add(@Valid @RequestBody BrandNameRequest request) {
		return brands.add(request.name()).map(BrandController::toResponse);
	}

	@PutMapping("/api/brands/{id}/name")
	Mono<BrandResponse> rename(@PathVariable long id, @Valid @RequestBody BrandNameRequest request) {
		return brands.rename(id, request.name()).map(BrandController::toResponse);
	}

	@DeleteMapping("/api/brands/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	Mono<Void> remove(@PathVariable long id) {
		return brands.remove(id);
	}

	private BrandSummaryResponse toSummary(BrandOverview overview) {
		return new BrandSummaryResponse(overview.brand().id(), overview.brand().name(),
				overview.platforms().stream().map(this::toPlatformHandles).toList());
	}

	private PlatformHandles toPlatformHandles(BrandPlatformCount count) {
		return new PlatformHandles(count.platformKey(), platforms.displayName(count.platformKey()), count.handles(),
				count.authorized(), count.stopped(), count.needsReconnect(), count.revoked());
	}

	private static BrandResponse toResponse(Brand brand) {
		return new BrandResponse(brand.id(), brand.name());
	}
}
