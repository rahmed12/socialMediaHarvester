package com.harvester.socialmediaharvester.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.DatabaseClient.GenericExecuteSpec;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.ListPage;
import com.harvester.socialmediaharvester.model.MetricSnapshot;
import com.harvester.socialmediaharvester.model.Post;
import com.harvester.socialmediaharvester.model.PostFilter;
import com.harvester.socialmediaharvester.model.PostInList;
import com.harvester.socialmediaharvester.model.PostState;
import com.harvester.socialmediaharvester.model.PostType;
import com.harvester.socialmediaharvester.model.TrackingWindows;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Posts of Handles not removed, with Handle, Brand, state and latest Metric Snapshot, filtered and paged in SQL.
 * Mapped by hand: Spring Data's projections read class files on first use, which blocks the event loop.
 */
@Repository
public class PostListRepository {

	/**
	 * The select with the state's CASE: each Platform's default Tracking Window is a row of the bound arrays, and a
	 * Handle's own window replaces it. A Platform without a default (no plug-in any more) has no row, so no window.
	 */
	private static final String LISTED_POSTS = """
			SELECT * FROM (
			    SELECT p.*, h.name AS handle_name, h.brand_id, b.name AS brand_name,
			           CASE WHEN p.unavailable_at IS NOT NULL THEN 'UNAVAILABLE'
			                WHEN COALESCE(p.published_at, p.first_seen_at) >= CAST(:now AS timestamptz)
			                     - make_interval(days => CASE WHEN w.days IS NOT NULL
			                                                  THEN COALESCE(h.tracking_window_days, w.days) END)
			                     THEN 'TRACKED'
			                ELSE 'FROZEN' END AS state,
			           m.id AS m_id, m.collection_run_id AS m_collection_run_id, m.label AS m_label,
			           m.raw_payload_id AS m_raw_payload_id, m.observed_at AS m_observed_at, m.views AS m_views,
			           m.likes AS m_likes, m.comments AS m_comments, m.shares AS m_shares, m.saves AS m_saves,
			           m.reach AS m_reach, m.watch_time_seconds AS m_watch_time_seconds,
			           m.average_view_duration_seconds AS m_average_view_duration_seconds,
			           m.authorization_id AS m_authorization_id,
			           (SELECT count(*) FROM metric_snapshot c WHERE c.post_id = p.id) AS metric_snapshots
			    FROM post p
			    JOIN handle h ON h.id = p.handle_id
			    JOIN brand b ON b.id = h.brand_id
			    LEFT JOIN unnest(CAST(:platformKeys AS TEXT[]), CAST(:defaultDays AS INT[])) AS w(platform_key, days)
			        ON w.platform_key = p.platform_key
			    LEFT JOIN LATERAL (
			        SELECT * FROM metric_snapshot s WHERE s.post_id = p.id
			        ORDER BY s.observed_at DESC, s.id DESC LIMIT 1
			    ) m ON true
			    WHERE h.status <> 'REMOVED'
			) listed
			""";

	/** Each filter switches itself off when its value is null; {@code :sort} picks which ORDER BY keys apply. */
	private static final String FIND_ALL = LISTED_POSTS + """
			WHERE (CAST(:handle AS BIGINT) IS NULL OR listed.handle_id = :handle)
			  AND (CAST(:brand AS BIGINT) IS NULL OR listed.brand_id = :brand)
			  AND (CAST(:platform AS TEXT) IS NULL OR listed.platform_key = :platform)
			  AND (CAST(:postType AS TEXT) IS NULL OR listed.post_type = :postType)
			  AND (CAST(:state AS TEXT) IS NULL OR listed.state = :state)
			  AND (CAST(:publishedSince AS timestamptz) IS NULL OR listed.published_at >= :publishedSince)
			  AND (CAST(:publishedBefore AS timestamptz) IS NULL OR listed.published_at < :publishedBefore)
			ORDER BY
			  CASE :sort WHEN 'MOST_VIEWS' THEN listed.m_views
			             WHEN 'MOST_LIKES' THEN listed.m_likes
			             WHEN 'MOST_COMMENTS' THEN listed.m_comments END DESC NULLS LAST,
			  CASE WHEN :sort = 'OLDEST' THEN listed.published_at END ASC NULLS LAST,
			  CASE WHEN :sort = 'OLDEST' THEN listed.id END ASC,
			  listed.published_at DESC NULLS LAST, listed.id DESC
			LIMIT :limit OFFSET :offset
			""";

	private static final String FIND_ONE = LISTED_POSTS + "WHERE listed.id = :post";

	private final DatabaseClient database;

	public PostListRepository(DatabaseClient database) {
		this.database = database;
	}

	/** One page of the Posts the filter lets through, in its order. */
	public Flux<PostInList> findAll(PostFilter filter, TrackingWindows windows, ListPage page) {
		GenericExecuteSpec query = withWindows(database.sql(FIND_ALL), windows);
		query = bindOrNull(query, "handle", filter.handleId(), Long.class);
		query = bindOrNull(query, "brand", filter.brandId(), Long.class);
		query = bindOrNull(query, "platform", filter.platformKey(), String.class);
		query = bindOrNull(query, "postType", filter.postType() == null ? null : filter.postType().name(),
				String.class);
		query = bindOrNull(query, "state", filter.state() == null ? null : filter.state().name(), String.class);
		query = bindOrNull(query, "publishedSince", filter.publishedSince(), Instant.class);
		query = bindOrNull(query, "publishedBefore", filter.publishedBefore(), Instant.class);
		return query.bind("sort", filter.sortOrDefault().name())
				.bind("limit", page.size())
				.bind("offset", page.offset())
				.map(PostListRepository::postInList)
				.all();
	}

	/** The Post, unless it has no row or its Handle is removed. */
	public Mono<PostInList> findOne(long postId, TrackingWindows windows) {
		return withWindows(database.sql(FIND_ONE), windows)
				.bind("post", postId)
				.map(PostListRepository::postInList)
				.one();
	}

	/** Binds the instant Tracking Windows end at, and each Platform's default window as a row of two arrays. */
	private static GenericExecuteSpec withWindows(GenericExecuteSpec query, TrackingWindows windows) {
		List<Map.Entry<String, Integer>> defaults = List.copyOf(windows.defaultDaysByPlatform().entrySet());
		return query.bind("now", windows.now())
				.bind("platformKeys", defaults.stream().map(Map.Entry::getKey).toArray(String[]::new))
				.bind("defaultDays", defaults.stream().map(Map.Entry::getValue).toArray(Integer[]::new));
	}

	private static <T> GenericExecuteSpec bindOrNull(GenericExecuteSpec query, String name, T value,
			Class<T> type) {
		return value == null ? query.bindNull(name, type) : query.bind(name, value);
	}

	private static PostInList postInList(Readable row) {
		return new PostInList(post(row), row.get("handle_name", String.class), row.get("brand_id", Long.class),
				row.get("brand_name", String.class), PostState.valueOf(row.get("state", String.class)),
				latestMetrics(row), row.get("metric_snapshots", Long.class));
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
