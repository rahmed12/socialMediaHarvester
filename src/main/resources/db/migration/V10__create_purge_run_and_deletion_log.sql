-- The daily purge (ADR 0009): one row per due time, so a failed or missed purge stays visible to the alerts module.
-- A Missed purge never started; failure names the kind of error, never deleted content.
CREATE TABLE purge_run (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    scheduled_for TIMESTAMPTZ NOT NULL UNIQUE,
    status        TEXT        NOT NULL CHECK (status IN ('RUNNING', 'SUCCEEDED', 'FAILED', 'MISSED')),
    started_at    TIMESTAMPTZ,
    ended_at      TIMESTAMPTZ,
    failure       TEXT,
    CHECK ((status = 'MISSED') = (started_at IS NULL)),
    CHECK ((status IN ('RUNNING', 'MISSED')) = (ended_at IS NULL))
);

-- What the harvester deleted and why (GLOSSARY.md): scope, reason, times and row counts, never the content.
CREATE TABLE deletion_log (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    purge_run_id      BIGINT      REFERENCES purge_run (id),
    platform_key      TEXT        NOT NULL,
    scope             TEXT        NOT NULL CHECK (scope IN ('PLATFORM', 'PLAIN_HANDLES')),
    reason            TEXT        NOT NULL
        CHECK (reason IN ('RAW_PAYLOAD_AGE', 'NORMALIZED_DATA_AGE', 'PLAIN_HANDLE_AGE', 'UNAVAILABLE_POSTS')),
    requested_at      TIMESTAMPTZ NOT NULL,
    completed_at      TIMESTAMPTZ NOT NULL,
    raw_payloads      BIGINT      NOT NULL CHECK (raw_payloads >= 0),
    posts             BIGINT      NOT NULL CHECK (posts >= 0),
    metric_snapshots  BIGINT      NOT NULL CHECK (metric_snapshots >= 0),
    handle_snapshots  BIGINT      NOT NULL CHECK (handle_snapshots >= 0),
    confirmation_code TEXT
);

CREATE INDEX deletion_log_completed_at_idx ON deletion_log (completed_at DESC, id DESC);
CREATE INDEX deletion_log_purge_run_id_idx ON deletion_log (purge_run_id);

-- A snapshot outlives the Raw Payload it came from (ADR 0006): the purge clears the reference, and the snapshot
-- can no longer be re-derived.
ALTER TABLE metric_snapshot ALTER COLUMN raw_payload_id DROP NOT NULL;
ALTER TABLE handle_snapshot ALTER COLUMN raw_payload_id DROP NOT NULL;

-- The purge finds rows by age per Platform.
CREATE INDEX raw_payload_platform_fetched_idx ON raw_payload (platform_key, fetched_at);
CREATE INDEX raw_payload_handle_payload_idx ON raw_payload (handle_id, id) WHERE platform_post_id IS NULL;
CREATE INDEX post_platform_last_seen_idx ON post (platform_key, last_seen_at);
CREATE INDEX metric_snapshot_observed_at_idx ON metric_snapshot (observed_at);
CREATE INDEX handle_snapshot_observed_at_idx ON handle_snapshot (observed_at);
