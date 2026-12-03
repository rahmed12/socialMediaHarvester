-- One pass over a Handle (GLOSSARY.md). tracking_window_days is the window this run read, the Handle's own or a
-- Tracking Window Override. cost is in the Platform's own Rate Limit units.
CREATE TABLE collection_run (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    handle_id            BIGINT      NOT NULL REFERENCES handle (id),
    kind                 TEXT        NOT NULL CHECK (kind IN ('SCHEDULED', 'MANUAL')),
    status               TEXT        NOT NULL CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'PARTIAL', 'FAILED')),
    tracking_window_days INT         NOT NULL CHECK (tracking_window_days > 0),
    cost                 INT         CHECK (cost >= 0),
    posts_collected      INT         CHECK (posts_collected >= 0),
    started_at           TIMESTAMPTZ NOT NULL,
    ended_at             TIMESTAMPTZ
);

CREATE INDEX collection_run_handle_id_idx ON collection_run (handle_id, started_at DESC);

-- A Post's or a Handle's part of one fetch, unchanged: the source of truth (ADR 0003). platform_post_id is NULL
-- for the Handle's own account payload.
CREATE TABLE raw_payload (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    collection_run_id BIGINT      NOT NULL REFERENCES collection_run (id),
    handle_id         BIGINT      NOT NULL REFERENCES handle (id),
    platform_key      TEXT        NOT NULL,
    platform_post_id  TEXT,
    label             TEXT        NOT NULL CHECK (label IN ('PUBLIC', 'PRIVATE')),
    endpoint          TEXT        NOT NULL,
    api_version       TEXT        NOT NULL,
    fetched_at        TIMESTAMPTZ NOT NULL,
    content           JSONB       NOT NULL
);

CREATE INDEX raw_payload_collection_run_id_idx ON raw_payload (collection_run_id);
CREATE INDEX raw_payload_post_idx ON raw_payload (platform_key, platform_post_id);

-- A Post in the shape common to all Platforms, updated in place from its latest Raw Payload.
CREATE TABLE post (
    id                    BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    handle_id             BIGINT      NOT NULL REFERENCES handle (id),
    platform_key          TEXT        NOT NULL,
    platform_post_id      TEXT        NOT NULL,
    published_at          TIMESTAMPTZ,
    permalink             TEXT,
    title                 TEXT,
    text                  TEXT,
    thumbnail_url         TEXT,
    media_url             TEXT,
    duration_seconds      NUMERIC,
    post_type             TEXT        NOT NULL
        CHECK (post_type IN ('VIDEO', 'SHORT', 'LIVE', 'IMAGE', 'CAROUSEL', 'REEL', 'TEXT', 'LINK', 'UNKNOWN')),
    native_type           TEXT,
    first_seen_at         TIMESTAMPTZ NOT NULL,
    last_seen_at          TIMESTAMPTZ NOT NULL,
    unavailable_at        TIMESTAMPTZ,
    latest_raw_payload_id BIGINT      NOT NULL REFERENCES raw_payload (id),
    CONSTRAINT post_platform_post_key UNIQUE (platform_key, platform_post_id)
);

CREATE INDEX post_handle_id_idx ON post (handle_id, published_at DESC);

-- Append-only engagement counts of a Post from one fetch. NULL means the Platform didn't give the value, never 0.
CREATE TABLE metric_snapshot (
    id                            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    post_id                       BIGINT      NOT NULL REFERENCES post (id),
    collection_run_id             BIGINT      NOT NULL REFERENCES collection_run (id),
    label                         TEXT        NOT NULL CHECK (label IN ('PUBLIC', 'PRIVATE')),
    raw_payload_id                BIGINT      NOT NULL REFERENCES raw_payload (id),
    observed_at                   TIMESTAMPTZ NOT NULL,
    views                         BIGINT,
    likes                         BIGINT,
    comments                      BIGINT,
    shares                        BIGINT,
    saves                         BIGINT,
    reach                         BIGINT,
    watch_time_seconds            NUMERIC,
    average_view_duration_seconds NUMERIC,
    CONSTRAINT metric_snapshot_post_run_label_key UNIQUE (post_id, collection_run_id, label)
);

-- Append-only account-wide counts of a Handle (followers or subscribers, number of Posts) from one run.
CREATE TABLE handle_snapshot (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    handle_id         BIGINT      NOT NULL REFERENCES handle (id),
    collection_run_id BIGINT      NOT NULL REFERENCES collection_run (id),
    label             TEXT        NOT NULL CHECK (label IN ('PUBLIC', 'PRIVATE')),
    raw_payload_id    BIGINT      NOT NULL REFERENCES raw_payload (id),
    observed_at       TIMESTAMPTZ NOT NULL,
    followers         BIGINT,
    post_count        BIGINT,
    CONSTRAINT handle_snapshot_handle_run_label_key UNIQUE (handle_id, collection_run_id, label)
);
