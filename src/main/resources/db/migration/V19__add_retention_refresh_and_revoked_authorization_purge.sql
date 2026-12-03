-- Retention for Authorized YouTube Handles (#47, ADR 0009).

-- A Retention Refresh is stored as a run of its own kind, so its Raw Payloads and Metric Snapshots point at it like a
-- Collection Run's. At most one waits per Handle.
ALTER TABLE collection_run DROP CONSTRAINT collection_run_kind_check;
ALTER TABLE collection_run
    ADD CONSTRAINT collection_run_kind_check CHECK (kind IN ('SCHEDULED', 'MANUAL', 'RETENTION_REFRESH'));
CREATE UNIQUE INDEX collection_run_one_waiting_retention_refresh_key ON collection_run (handle_id)
    WHERE status = 'QUEUED' AND kind = 'RETENTION_REFRESH';

-- The purge's Revoked-Authorization rule writes its own Deletion Log entries.
ALTER TABLE deletion_log DROP CONSTRAINT deletion_log_scope_check;
ALTER TABLE deletion_log ADD CONSTRAINT deletion_log_scope_check
    CHECK (scope IN ('PLATFORM', 'PLAIN_HANDLES', 'REVOKED_AUTHORIZATIONS'));
ALTER TABLE deletion_log DROP CONSTRAINT deletion_log_reason_check;
ALTER TABLE deletion_log ADD CONSTRAINT deletion_log_reason_check
    CHECK (reason IN ('RAW_PAYLOAD_AGE', 'NORMALIZED_DATA_AGE', 'PLAIN_HANDLE_AGE', 'UNAVAILABLE_POSTS',
                      'WHOLE_PLATFORM_PURGE', 'REVOKED_AUTHORIZATION'));

-- The scheduler looks for Frozen Posts whose last fetch is old enough to refresh.
CREATE INDEX post_handle_last_seen_idx ON post (handle_id, last_seen_at) WHERE unavailable_at IS NULL;
