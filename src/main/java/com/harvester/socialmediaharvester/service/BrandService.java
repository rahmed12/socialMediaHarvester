package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.harvester.socialmediaharvester.exception.BrandNameInUseException;
import com.harvester.socialmediaharvester.exception.BrandNotFoundException;
import com.harvester.socialmediaharvester.model.Brand;
import com.harvester.socialmediaharvester.model.BrandOverview;
import com.harvester.socialmediaharvester.model.BrandPlatformCount;
import com.harvester.socialmediaharvester.repository.BrandRepository;
import com.harvester.socialmediaharvester.repository.HandleListRepository;
import com.harvester.socialmediaharvester.repository.HandleRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Brands: names are trimmed and unique in any case among Brands not removed (the database's unique index decides).
 * Removing a Brand removes its Handles; both keep their rows, so no data is deleted at once.
 */
@Service
public class BrandService {

	private final BrandRepository brands;
	private final HandleRepository handles;
	private final HandleListRepository handleLists;
	private final Clock clock;

	public BrandService(BrandRepository brands, HandleRepository handles, HandleListRepository handleLists,
			Clock clock) {
		this.brands = brands;
		this.handles = handles;
		this.handleLists = handleLists;
		this.clock = clock;
	}

	/** Fails with {@link BrandNameInUseException} when another Brand has this name in any case. */
	public Mono<Brand> add(String name) {
		return brands.save(new Brand(null, name.trim(), clock.instant(), null))
				.onErrorMap(DuplicateKeyException.class, BrandNameInUseException::new);
	}

	/** Fails with {@link BrandNotFoundException} or {@link BrandNameInUseException}. */
	public Mono<Brand> rename(long id, String name) {
		return find(id)
				.map(brand -> brand.withName(name.trim()))
				.flatMap(brands::save)
				.onErrorMap(DuplicateKeyException.class, BrandNameInUseException::new);
	}

	/** Fails with {@link BrandNotFoundException} when no Brand, or only a removed one, has this id. */
	public Mono<Brand> find(long id) {
		return brands.findNotRemoved(id).switchIfEmpty(Mono.error(BrandNotFoundException::new));
	}

	/** Every Brand not removed, by name, with its Handle counts per Platform. */
	public Flux<BrandOverview> overview() {
		return handleLists.countPerBrandAndPlatform()
				.collectMultimap(BrandPlatformCount::brandId)
				.flatMapMany(counts -> brands.findAllNotRemoved()
						.map(brand -> new BrandOverview(brand, List.copyOf(countsOf(brand, counts)))));
	}

	private static Collection<BrandPlatformCount> countsOf(Brand brand,
			Map<Long, Collection<BrandPlatformCount>> counts) {
		return counts.getOrDefault(brand.id(), List.of());
	}

	/** Removes the Brand and all its Handles together. Fails with {@link BrandNotFoundException}. */
	@Transactional
	public Mono<Void> remove(long id) {
		return find(id)
				.flatMap(brand -> handles.removeAllOfBrand(brand.id())
						.then(brands.save(brand.removedAt(clock.instant()))))
				.then();
	}
}
