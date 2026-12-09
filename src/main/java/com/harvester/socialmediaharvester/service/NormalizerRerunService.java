package com.harvester.socialmediaharvester.service;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.exception.HandleNotFoundException;
import com.harvester.socialmediaharvester.model.NormalizerRerun;
import com.harvester.socialmediaharvester.model.RawPayload;
import com.harvester.socialmediaharvester.repository.HandleRepository;
import com.harvester.socialmediaharvester.repository.RawPayloadRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Re-runs the Normalizer over a Handle's or Platform's remaining Raw Payloads after a mapping fix (ADR 0003).
 * Each is re-derived in its own transaction, oldest first, so a re-run that fails part way can simply run again.
 */
@Service
public class NormalizerRerunService {

	private final HandleRepository handles;
	private final RawPayloadRepository rawPayloads;
	private final Normalizer normalizer;
	private final PlatformRegistry platforms;

	public NormalizerRerunService(HandleRepository handles, RawPayloadRepository rawPayloads, Normalizer normalizer,
			PlatformRegistry platforms) {
		this.handles = handles;
		this.rawPayloads = rawPayloads;
		this.normalizer = normalizer;
		this.platforms = platforms;
	}

	/** Fails with {@link HandleNotFoundException}, or {@code UnknownPlatformException} when its plug-in is gone. */
	public Mono<NormalizerRerun> rerunForHandle(long handleId) {
		return handles.findNotRemoved(handleId)
				.switchIfEmpty(Mono.error(HandleNotFoundException::new))
				.flatMap(handle -> rerun(rawPayloads.findAllOfHandle(handleId), platforms.known(handle.platformKey())));
	}

	/** Fails with {@code UnknownPlatformException}. */
	public Mono<NormalizerRerun> rerunForPlatform(String platformKey) {
		return Mono.fromSupplier(() -> platforms.known(platformKey))
				.flatMap(platform -> rerun(rawPayloads.findAllOfPlatform(platform.key()), platform));
	}

	private Mono<NormalizerRerun> rerun(Flux<RawPayload> payloads, Platform platform) {
		return payloads
				.concatMap(payload -> normalizer.rederive(payload, platform))
				.reduce(NormalizerRerun.NOTHING, NormalizerRerun::plus);
	}
}
