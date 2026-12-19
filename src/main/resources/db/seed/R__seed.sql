-- What a screen check needs on the agent workflows' fresh database; only .github/actions/agent-database's
-- SPRING_FLYWAY_LOCATIONS names db/seed (#152). Times follow the migration's, so Posts stay Tracked and no purge is
-- due. The first Admin is the app's own.

-- Flyway runs a changed seed again on a database it already filled, so it fills only one without Brands.
DO $seed$
DECLARE
    nba_platform_account_id CONSTANT TEXT := 'UCWJ2lWNubArHWmf3FIHbfcQ';
    seeded_at CONSTANT TIMESTAMPTZ := date_trunc('hour', now());
    utc_timestamp_format CONSTANT TEXT := 'YYYY-MM-DD"T"HH24:MI:SS"Z"';
BEGIN
    IF EXISTS (SELECT FROM brand) THEN
        RETURN;
    END IF;

    INSERT INTO brand (name, created_at)
    VALUES ('NBA', seeded_at - INTERVAL '7 days');

    INSERT INTO handle (brand_id, platform_key, platform_account_id, name, status, created_at)
    SELECT id, 'youtube', nba_platform_account_id, '@NBA', 'ACTIVE', created_at
    FROM brand
    WHERE name = 'NBA';

    INSERT INTO collection_run (handle_id, kind, status, tracking_window_days, cost, posts_collected, started_at,
                                ended_at)
    SELECT id, 'SCHEDULED', 'COMPLETED', 14, 3, 3, seeded_at - INTERVAL '1 day',
           seeded_at - INTERVAL '1 day' + INTERVAL '3 minutes'
    FROM handle
    WHERE platform_account_id = nba_platform_account_id;

    -- Each Post's videos.list item, as YouTube returns it; the post and metric_snapshot rows below are read from it as
    -- the Normalizer would (platforms/youtube.yml).
    INSERT INTO raw_payload (collection_run_id, handle_id, platform_key, platform_post_id, label, endpoint, api_version,
                             fetched_at, content)
    SELECT r.id, r.handle_id, 'youtube', v.video_id, 'PUBLIC', 'videos.list', 'v3', r.ended_at,
           jsonb_build_object(
               'kind', 'youtube#video',
               'id', v.video_id,
               'snippet', jsonb_build_object(
                   'publishedAt', to_char((seeded_at - v.age) AT TIME ZONE 'UTC', utc_timestamp_format),
                   'channelId', nba_platform_account_id,
                   'title', v.title,
                   'description', v.description,
                   'thumbnails', jsonb_build_object('high', jsonb_build_object(
                       'url', 'https://i.ytimg.com/vi/' || v.video_id || '/hqdefault.jpg',
                       'width', 480, 'height', 360)),
                   'channelTitle', 'NBA'),
               'contentDetails', jsonb_build_object('duration', v.duration),
               'statistics', jsonb_strip_nulls(jsonb_build_object(
                   'viewCount', v.views::text, 'likeCount', v.likes::text, 'commentCount', v.comments::text)))
    FROM collection_run r
    JOIN handle h ON h.id = r.handle_id
    CROSS JOIN (VALUES
        ('Xq8VlTnD2aA', 'Top 10 Plays of the Night', 'The top plays from last night''s action.', 'PT4M12S',
         INTERVAL '2 days', 1523004, 40211, 2310),
        ('Lw3pQmZ7cFo', 'NBA Postgame Show', 'Highlights and analysis after the final buzzer.', 'PT1H2M3S',
         INTERVAL '4 days', 88412, NULL, 512),
        ('Rt5nYb0kJeU', 'Every Buzzer Beater This Season So Far', 'Every game-winner at the buzzer, in order.',
         'PT9M58S', INTERVAL '6 days', 640200, 15020, 980)
    ) AS v (video_id, title, description, duration, age, views, likes, comments)
    WHERE h.platform_account_id = nba_platform_account_id
      AND r.status = 'COMPLETED';

    INSERT INTO post (handle_id, platform_key, platform_post_id, published_at, permalink, title, text, thumbnail_url,
                      duration_seconds, post_type, native_type, first_seen_at, last_seen_at, latest_raw_payload_id)
    SELECT handle_id, platform_key, platform_post_id, CAST(content #>> '{snippet,publishedAt}' AS TIMESTAMPTZ),
           'https://www.youtube.com/watch?v=' || platform_post_id, content #>> '{snippet,title}',
           content #>> '{snippet,description}', content #>> '{snippet,thumbnails,high,url}',
           EXTRACT(EPOCH FROM CAST(content #>> '{contentDetails,duration}' AS INTERVAL)), 'VIDEO', content ->> 'kind',
           fetched_at, fetched_at, id
    FROM raw_payload
    WHERE endpoint = 'videos.list';

    INSERT INTO metric_snapshot (post_id, collection_run_id, label, raw_payload_id, observed_at, views, likes, comments)
    SELECT p.id, rp.collection_run_id, 'PUBLIC', rp.id, rp.fetched_at,
           CAST(rp.content #>> '{statistics,viewCount}' AS BIGINT),
           CAST(rp.content #>> '{statistics,likeCount}' AS BIGINT),
           CAST(rp.content #>> '{statistics,commentCount}' AS BIGINT)
    FROM post p
    JOIN raw_payload rp ON rp.id = p.latest_raw_payload_id;

    -- The latest run Failed, so FailedRunAlerts keeps its Alert open; the message is the one it raises.
    INSERT INTO collection_run (handle_id, kind, status, tracking_window_days, cost, started_at, ended_at)
    SELECT id, 'SCHEDULED', 'FAILED', 14, 1, seeded_at - INTERVAL '2 hours',
           seeded_at - INTERVAL '2 hours' + INTERVAL '1 minute'
    FROM handle
    WHERE platform_account_id = nba_platform_account_id;

    INSERT INTO alert (kind, subject, handle_id, message, state, raised_at)
    SELECT 'FAILED_RUN', 'handle:' || h.id, h.id,
           'Collection Run #' || r.id || ' of ' || h.name || ' failed at '
               || to_char(r.ended_at AT TIME ZONE 'UTC', utc_timestamp_format) || '.',
           'OPEN', r.ended_at
    FROM collection_run r
    JOIN handle h ON h.id = r.handle_id
    WHERE r.status = 'FAILED';
END
$seed$;
