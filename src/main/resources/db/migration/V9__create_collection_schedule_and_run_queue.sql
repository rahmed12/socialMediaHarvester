-- A Handle's Collection Schedule (ADR 0008): one or more UTC clock times and one day rule. Only the columns of its
-- own day rule are filled. next_run_at is the next time a regular run falls due, anchored to the clock.
CREATE TABLE collection_schedule (
    handle_id   BIGINT      PRIMARY KEY REFERENCES handle (id),
    times       TIME[]      NOT NULL CHECK (cardinality(times) > 0),
    day_rule    TEXT        NOT NULL CHECK (day_rule IN ('EVERY_DAY', 'WEEKDAYS', 'MONTH_DAYS', 'EVERY_N_DAYS')),
    weekdays    TEXT[]      CHECK (cardinality(weekdays) > 0),
    month_days  INT[]       CHECK (cardinality(month_days) > 0 AND 1 <= ALL (month_days) AND 31 >= ALL (month_days)),
    every_days  INT         CHECK (every_days > 0),
    start_date  DATE,
    next_run_at TIMESTAMPTZ NOT NULL,
    CHECK ((day_rule = 'WEEKDAYS') = (weekdays IS NOT NULL)),
    CHECK ((day_rule = 'MONTH_DAYS') = (month_days IS NOT NULL)),
    CHECK ((day_rule = 'EVERY_N_DAYS') = (every_days IS NOT NULL AND start_date IS NOT NULL)),
    CHECK (day_rule = 'EVERY_N_DAYS' OR (every_days IS NULL AND start_date IS NULL))
);

CREATE INDEX collection_schedule_next_run_at_idx ON collection_schedule (next_run_at);

-- The run queue: a QUEUED run waits, due since due_at, until an app instance claims it (claimed_by) and starts it.
ALTER TABLE collection_run ALTER COLUMN started_at DROP NOT NULL;
ALTER TABLE collection_run ADD COLUMN due_at TIMESTAMPTZ;
ALTER TABLE collection_run ADD COLUMN claimed_by TEXT;
ALTER TABLE collection_run ADD CONSTRAINT collection_run_started_unless_queued
    CHECK (status = 'QUEUED' OR started_at IS NOT NULL);

-- At most one waiting regular run and one running run per Handle.
CREATE UNIQUE INDEX collection_run_one_waiting_scheduled_key ON collection_run (handle_id)
    WHERE status = 'QUEUED' AND kind = 'SCHEDULED';
CREATE UNIQUE INDEX collection_run_one_running_key ON collection_run (handle_id) WHERE status = 'RUNNING';
CREATE INDEX collection_run_queued_idx ON collection_run (due_at) WHERE status = 'QUEUED';
