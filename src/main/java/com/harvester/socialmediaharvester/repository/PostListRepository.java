package com.harvester.socialmediaharvester.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
import com.harvester.socialmediaharvester.model.PostSort;
import com.harvester.socialmediaharvester.model.PostState;
import com.harvester.socialmediaharvester.model.PostType;
import com.harvester.socialmediaharvester.model.TrackingWindows;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Posts of Handles not removed, with their Handle, Brand, state and latest Metric Snapshot, filtered, sorted and
 * paged in the database. Rows are mapped by hand: Spring Data's projections read class files on first use, which
 * blocks the event loop.
 */
@Repository
public class PostListRepository {

	private static final String LISTED_POSTS = """
			SELECT * FROM (
			    SELECT p.*, h.name AS handle_name, h.brand_id, b.name AS brand_name,
			           CASE WHEN p.unavailable_at IS NOT NULL THEN 'UNAVAILABLE'
			                WHEN COALESCE(p.published_at, p.first_seen_at) >= %s THEN 'TRACKED'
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
			    LEFT JOIN LATERAL (
			        SELECT * FROM metric_snapshot s WHERE s.post_id = p.id
			        ORDER BY s.observed_at DESC, s.id DESC LIMIT 1
			    ) m ON true
			    WHERE h.status <> 'REMOVED'
			) listed
			WHERE true
			""";

	private final DatabaseClient database;

	public PostListRepository(DatabaseClient database) {
		this.database = database;
	}

	/** One page of the Posts the filter lets through, in its order. */
	public Flux<PostInList> findAll(PostFilter filter, TrackingWindows windows, ListPage page) {
		Map<String, Object> parameters = new LinkedHashMap<>();
		StringBuilder sql = new StringBuilder(listedPosts(windows, parameters));
		addFilters(filter, sql, parameters);
		sql.append(" ORDER BY ").append(orderBy(filter.sortOrDefault())).append(" LIMIT :limit OFFSET :offset");
		parameters.put("limit", page.size());
		parameters.put("offset", page.offset());
		return bound(database.sql(sql.toString()), parameters)
				.map(PostListRepository::postInList)
				.all();
	}

	/** The Post, unless it has no row or its Handle is removed. */
	public Mono<PostInList> findOne(long postId, TrackingWindows windows) {
		Map<String, Object> parameters = new LinkedHashMap<>();
		String sql = listedPosts(windows, parameters) + " AND listed.id = :post";
		parameters.put("post", postId);
		return bound(database.sql(sql), parameters)
				.map(PostListRepository::postInList)
				.one();
	}

	/**
	 * The select with the state's CASE: each Platform's default Tracking Window is bound as a parameter, and a
	 * Handle's own window replaces it. A Platform without a default (no plug-in any more) has no window at all.
	 */
	private static String listedPosts(TrackingWindows windows, Map<String, Object> parameters) {
		List<String> whens = new ArrayList<>();
		for (Map.Entry<String, Integer> window : windows.defaultDaysByPlatform().entrySet()) {
			int index = whens.size();
			whens.add("WHEN :platform" + index + " THEN CAST(:defaultDays" + index + " AS INT)");
			parameters.put("platform" + index, window.getKey());
			parameters.put("defaultDays" + index, window.getValue());
		}
		parameters.put("now", windows.now());
		String defaultDays = whens.isEmpty()
				? "CAST(NULL AS INT)"
				: "(CASE p.platform_key " + String.join(" ", whens) + " END)";
		String windowDays = "CASE WHEN %1$s IS NULL THEN NULL ELSE COALESCE(h.tracking_window_days, %1$s) END"
				.formatted(defaultDays);
		return LISTED_POSTS.formatted("CAST(:now AS timestamptz) - make_interval(days => " + windowDays + ")");
	}

	private static void addFilters(PostFilter filter, StringBuilder sql, Map<String, Object> parameters) {
		addFilter(sql, parameters, "listed.handle_id = :handle", "handle", filter.handleId());
		addFilter(sql, parameters, "listed.brand_id = :brand", "brand", filter.brandId());
		addFilter(sql, parameters, "listed.platform_key = :platform", "platform", filter.platformKey());
		addFilter(sql, parameters, "listed.post_type = :postType", "postType",
				filter.postType() == null ? null : filter.postType().name());
		addFilter(sql, parameters, "listed.state = :state", "state",
				filter.state() == null ? null : filter.state().name());
		addFilter(sql, parameters, "listed.published_at >= :publishedSince", "publishedSince",
				filter.publishedSince());
		addFilter(sql, parameters, "listed.published_at < :publishedBefore", "publishedBefore",
				filter.publishedBefore());
	}

	private static void addFilter(StringBuilder sql, Map<String, Object> parameters, String condition, String name,
			Object value) {
		if (value != null) {
			sql.append(" AND ").append(condition);
			parameters.put(name, value);
		}
	}

	private static String orderBy(PostSort sort) {
		String newestFirst = "listed.published_at DESC NULLS LAST, listed.id DESC";
		return switch (sort) {
			case NEWEST -> newestFirst;
			case OLDEST -> "listed.published_at ASC NULLS LAST, listed.id ASC";
			case MOST_VIEWS -> "listed.m_views DESC NULLS LAST, " + newestFirst;
			case MOST_LIKES -> "listed.m_likes DESC NULLS LAST, " + newestFirst;
			case MOST_COMMENTS -> "listed.m_comments DESC NULLS LAST, " + newestFirst;
		};
	}

	private static GenericExecuteSpec bound(GenericExecuteSpec spec, Map<String, Object> parameters) {
		GenericExecuteSpec bound = spec;
		for (Map.Entry<String, Object> parameter : parameters.entrySet()) {
			bound = bound.bind(parameter.getKey(), parameter.getValue());
		}
		return bound;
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
