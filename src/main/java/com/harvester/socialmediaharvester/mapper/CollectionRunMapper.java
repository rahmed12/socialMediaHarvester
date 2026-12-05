package com.harvester.socialmediaharvester.mapper;

import com.harvester.socialmediaharvester.dto.CollectionRunResponse;
import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.CollectionRunSummary;

/** A Collection Run as the API shows it, for a Handle's Runs tab and for the Manual Runs just started. */
public final class CollectionRunMapper {

	private CollectionRunMapper() {
	}

	/** The run with the account counts it recorded. */
	public static CollectionRunResponse toResponse(CollectionRunSummary summary) {
		return toResponse(summary.run(), summary.followers(), summary.postCount());
	}

	/** A run that has recorded no account counts, such as one just queued. */
	public static CollectionRunResponse toResponse(CollectionRun run) {
		return toResponse(run, null, null);
	}

	private static CollectionRunResponse toResponse(CollectionRun run, Long followers, Long postCount) {
		return new CollectionRunResponse(run.id(), run.handleId(), run.kind(), run.status(), run.trackingWindowDays(),
				run.overrideDays(), run.cost(), run.postsCollected(), followers, postCount, run.startedAt(),
				run.endedAt(), run.dueAt());
	}
}
