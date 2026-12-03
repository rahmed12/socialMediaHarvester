-- A whole-Platform purge (GLOSSARY.md): an Admin asks for it, and the next daily purge (ADR 0009) deletes everything
-- collected from that Platform, then records which purge did it. At most one waits per Platform.
CREATE TABLE platform_purge (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    platform_key TEXT        NOT NULL,
    requested_at TIMESTAMPTZ NOT NULL,
    purge_run_id BIGINT      REFERENCES purge_run (id),
    completed_at TIMESTAMPTZ,
    CHECK ((purge_run_id IS NULL) = (completed_at IS NULL))
);

CREATE UNIQUE INDEX platform_purge_one_waiting_idx ON platform_purge (platform_key) WHERE completed_at IS NULL;

-- The Deletion Log names a whole-Platform purge as its own reason.
ALTER TABLE deletion_log DROP CONSTRAINT deletion_log_reason_check;
ALTER TABLE deletion_log ADD CONSTRAINT deletion_log_reason_check
    CHECK (reason IN ('RAW_PAYLOAD_AGE', 'NORMALIZED_DATA_AGE', 'PLAIN_HANDLE_AGE', 'UNAVAILABLE_POSTS',
                      'WHOLE_PLATFORM_PURGE'));
