-- Flyway reruns a changed repeatable migration, also on a database an earlier version of it filled.
DO $seed$
DECLARE
    nba_channel_id CONSTANT TEXT := 'UCWJ2lWNubArHWmf3FIHbfcQ';
    youtube_default_tracking_window_days CONSTANT INTEGER := 14;
    seeded_at CONSTANT TIMESTAMPTZ := date_trunc('hour', now());
    nba_added_at CONSTANT TIMESTAMPTZ := seeded_at - INTERVAL '7 days';
    completed_run_started_at CONSTANT TIMESTAMPTZ := seeded_at - INTERVAL '1 day';
    completed_run_ended_at CONSTANT TIMESTAMPTZ := completed_run_started_at + INTERVAL '3 minutes';
    failed_run_started_at CONSTANT TIMESTAMPTZ := seeded_at - INTERVAL '2 hours';
    failed_run_ended_at CONSTANT TIMESTAMPTZ := failed_run_started_at + INTERVAL '1 minute';
    utc_timestamp_format CONSTANT TEXT := 'YYYY-MM-DD"T"HH24:MI:SS"Z"';
    nba_brand_id BIGINT;
    nba_handle_id BIGINT;
    completed_run_id BIGINT;
    failed_run_id BIGINT;
BEGIN
    IF EXISTS (SELECT FROM brand) THEN
        RETURN;
    END IF;

    INSERT INTO brand (name, created_at)
    VALUES ('NBA', nba_added_at)
    RETURNING id INTO nba_brand_id;

    INSERT INTO handle (brand_id, platform_key, platform_account_id, name, status, created_at)
    VALUES (nba_brand_id, 'youtube', nba_channel_id, '@NBA', 'ACTIVE', nba_added_at)
    RETURNING id INTO nba_handle_id;

    INSERT INTO collection_run (handle_id, kind, status, tracking_window_days, cost, posts_collected, started_at,
                                ended_at)
    VALUES (nba_handle_id, 'SCHEDULED', 'COMPLETED', youtube_default_tracking_window_days, 3, 3,
            completed_run_started_at, completed_run_ended_at)
    RETURNING id INTO completed_run_id;

    WITH nba_video (video_id, title, description, duration, age, views, likes, comments) AS (
        VALUES
            ('Xq8VlTnD2aA', 'Top 10 Plays of the Night', 'The top plays from last night''s action.', 'PT4M12S',
             INTERVAL '2 days', 1523004, 40211, 2310),
            ('Lw3pQmZ7cFo', 'NBA Postgame Show', 'Highlights and analysis after the final buzzer.', 'PT1H2M3S',
             INTERVAL '4 days', 88412, NULL, 512),
            ('Rt5nYb0kJeU', 'Every Buzzer Beater This Season So Far', 'Every game-winner at the buzzer, in order.',
             'PT9M58S', INTERVAL '6 days', 640200, 15020, 980)
    ),
    videos_list_item (video_id, content) AS (
        SELECT video_id,
               jsonb_build_object(
                   'kind', 'youtube#video',
                   'id', video_id,
                   'snippet', jsonb_build_object(
                       'publishedAt', to_char((seeded_at - age) AT TIME ZONE 'UTC', utc_timestamp_format),
                       'channelId', nba_channel_id,
                       'title', title,
                       'description', description,
                       'thumbnails', jsonb_build_object('high', jsonb_build_object(
                           'url', 'https://i.ytimg.com/vi/' || video_id || '/hqdefault.jpg',
                           'width', 480, 'height', 360)),
                       'channelTitle', 'NBA'),
                   'contentDetails', jsonb_build_object('duration', duration),
                   'statistics', jsonb_strip_nulls(jsonb_build_object(
                       'viewCount', views::text, 'likeCount', likes::text, 'commentCount', comments::text)))
        FROM nba_video
    )
    INSERT INTO raw_payload (collection_run_id, handle_id, platform_key, platform_post_id, label, endpoint, api_version,
                             fetched_at, content)
    SELECT completed_run_id, nba_handle_id, 'youtube', video_id, 'PUBLIC', 'videos.list', 'v3', completed_run_ended_at,
           content
    FROM videos_list_item;

    INSERT INTO post (handle_id, platform_key, platform_post_id, published_at, permalink, title, text, thumbnail_url,
                      duration_seconds, post_type, native_type, first_seen_at, last_seen_at, latest_raw_payload_id)
    SELECT handle_id, platform_key, platform_post_id, CAST(content #>> '{snippet,publishedAt}' AS TIMESTAMPTZ),
           'https://www.youtube.com/watch?v=' || platform_post_id, content #>> '{snippet,title}',
           content #>> '{snippet,description}', content #>> '{snippet,thumbnails,high,url}',
           EXTRACT(EPOCH FROM CAST(content #>> '{contentDetails,duration}' AS INTERVAL)), 'VIDEO', content ->> 'kind',
           fetched_at, fetched_at, id
    FROM raw_payload
    WHERE collection_run_id = completed_run_id;

    INSERT INTO metric_snapshot (post_id, collection_run_id, label, raw_payload_id, observed_at, views, likes, comments)
    SELECT p.id, rp.collection_run_id, 'PUBLIC', rp.id, rp.fetched_at,
           CAST(rp.content #>> '{statistics,viewCount}' AS BIGINT),
           CAST(rp.content #>> '{statistics,likeCount}' AS BIGINT),
           CAST(rp.content #>> '{statistics,commentCount}' AS BIGINT)
    FROM post p
    JOIN raw_payload rp ON rp.id = p.latest_raw_payload_id;

    -- FailedRunAlerts keeps the Alert open until a later run Completes; the message is the one it raises.
    INSERT INTO collection_run (handle_id, kind, status, tracking_window_days, cost, started_at, ended_at)
    VALUES (nba_handle_id, 'SCHEDULED', 'FAILED', youtube_default_tracking_window_days, 1, failed_run_started_at,
            failed_run_ended_at)
    RETURNING id INTO failed_run_id;

    INSERT INTO alert (kind, subject, handle_id, message, state, raised_at)
    SELECT 'FAILED_RUN', 'handle:' || id, id,
           'Collection Run #' || failed_run_id || ' of ' || name || ' failed at '
               || to_char(failed_run_ended_at AT TIME ZONE 'UTC', utc_timestamp_format) || '.',
           'OPEN', failed_run_ended_at
    FROM handle
    WHERE id = nba_handle_id;
END
$seed$;
