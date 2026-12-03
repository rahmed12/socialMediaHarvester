package com.harvester.socialmediaharvester.repository;

import java.math.BigDecimal;
import java.time.Instant;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.MetricSnapshot;
import com.harvester.socialmediaharvester.model.Post;
import com.harvester.socialmediaharvester.model.PostInList;
import com.harvester.socialmediaharvester.model.PostType;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;

/**
 * Posts with their latest Metric Snapshot, mapped by hand: Spring Data's projections read class files on first use,
 * which blocks the event loop.
 */
@Repository
public class PostListRepository {

	private final DatabaseClient database;

	public PostListRepository(DatabaseClient database) {
		this.database = database;
	}

	/** The Handle's Posts, the latest published first. */
	public Flux<PostInList> findAllOfHandle(long handleId) {
		return database.sql("""
				SELECT p.*,
				       m.id AS m_id, m.collection_run_id AS m_collection_run_id, m.label AS m_label,
				       m.raw_payload_id AS m_raw_payload_id, m.observed_at AS m_observed_at, m.views AS m_views,
				       m.likes AS m_likes, m.comments AS m_comments, m.shares AS m_shares, m.saves AS m_saves,
				       m.reach AS m_reach, m.watch_time_seconds AS m_watch_time_seconds,
				       m.average_view_duration_seconds AS m_average_view_duration_seconds,
				       m.authorization_id AS m_authorization_id,
				       (SELECT count(*) FROM metric_snapshot c WHERE c.post_id = p.id) AS metric_snapshots
				FROM post p
				LEFT JOIN LATERAL (
				    SELECT * FROM metric_snapshot s WHERE s.post_id = p.id
				    ORDER BY s.observed_at DESC, s.id DESC LIMIT 1
				) m ON true
				WHERE p.handle_id = :handle
				ORDER BY p.published_at DESC NULLS LAST, p.id DESC
				""")
				.bind("handle", handleId)
				.map(row -> new PostInList(post(row), latestMetrics(row), row.get("metric_snapshots", Long.class)))
				.all();
	}

	private static Post post(Readable row) {
		return new Post(row.get("id", Long.class), row.get("handle_id", Long.class),
				row.get("platform_key", String.class), row.get("platform_post_id", String.class),
				row.get("published_at", Instant.class), row.get("permalink", String.class),
				row.get("title", String.class), row.get("text", String.class), row.get("thumbnail_url", String.class),
				row.get("media_url", String.class), row.get("duration_seconds", BigDecimal.class),
				PostType.valueOf(row.get("post_type", String.class)), row.get("native_type", String.class),
				row.get("first_seen_at", Instant.class), row.get("last_seen_at", Instant.class),
				row.get("unavailable_at", Instant.class), row.get("latest_raw_payload_id", Long.class));
	}

	private static MetricSnapshot latestMetrics(Readable row) {
		Long id = row.get("m_id", Long.class);
		if (id == null) {
			return null;
		}
		return new MetricSnapshot(id, row.get("id", Long.class), row.get("m_collection_run_id", Long.class),
				DataLabel.valueOf(row.get("m_label", String.class)), row.get("m_raw_payload_id", Long.class),
				row.get("m_observed_at", Instant.class), row.get("m_views", Long.class),
				row.get("m_likes", Long.class), row.get("m_comments", Long.class), row.get("m_shares", Long.class),
				row.get("m_saves", Long.class), row.get("m_reach", Long.class),
				row.get("m_watch_time_seconds", BigDecimal.class),
				row.get("m_average_view_duration_seconds", BigDecimal.class),
				row.get("m_authorization_id", Long.class));
	}
}
