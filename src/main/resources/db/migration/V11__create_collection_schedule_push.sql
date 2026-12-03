-- Slot staggering (ADR 0008): a schedule time moved to another slot because its own had no room for the Handle's
-- expected cost. A row stays while the Handle keeps the assigned time; the alerts raise Rate Limit pressure from it.
CREATE TABLE collection_schedule_push (
    handle_id      BIGINT      NOT NULL REFERENCES collection_schedule (handle_id) ON DELETE CASCADE,
    assigned_time  TIME        NOT NULL,
    requested_time TIME        NOT NULL,
    expected_cost  BIGINT      NOT NULL CHECK (expected_cost >= 0),
    pushed_at      TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (handle_id, assigned_time)
);

-- The expected cost of a Handle is its last Completed run's cost.
CREATE INDEX collection_run_completed_idx ON collection_run (handle_id, ended_at DESC) WHERE status = 'COMPLETED';
