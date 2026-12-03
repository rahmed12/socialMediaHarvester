-- Alerts (#43): raised when a check finds a problem, closed when a later check no longer finds it; an Operator or
-- Admin may acknowledge one meanwhile. subject names what the problem is about (a Handle, a purge due time), so a
-- problem has at most one alert that isn't closed. A new kind of alert re-creates alert_kind_check listing every kind.
CREATE TABLE alert (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    kind            TEXT        NOT NULL,
    subject         TEXT        NOT NULL,
    handle_id       BIGINT      REFERENCES handle (id),
    message         TEXT        NOT NULL,
    state           TEXT        NOT NULL CHECK (state IN ('OPEN', 'ACKNOWLEDGED', 'CLOSED')),
    raised_at       TIMESTAMPTZ NOT NULL,
    acknowledged_at TIMESTAMPTZ,
    acknowledged_by BIGINT      REFERENCES user_account (id),
    closed_at       TIMESTAMPTZ,
    emailed_at      TIMESTAMPTZ,
    CONSTRAINT alert_kind_check CHECK (kind IN ('FAILED_RUN', 'STOPPED_HANDLE', 'STALE_HANDLE',
                                                'RATE_LIMIT_PRESSURE', 'PURGE_FAILED', 'PURGE_MISSED')),
    CHECK ((acknowledged_at IS NULL) = (acknowledged_by IS NULL)),
    CHECK (state <> 'OPEN' OR acknowledged_at IS NULL),
    CHECK (state <> 'ACKNOWLEDGED' OR acknowledged_at IS NOT NULL),
    CHECK ((state = 'CLOSED') = (closed_at IS NOT NULL))
);

CREATE UNIQUE INDEX alert_one_unclosed_per_problem_key ON alert (kind, subject) WHERE state <> 'CLOSED';
CREATE INDEX alert_closed_at_idx ON alert (closed_at DESC) WHERE state = 'CLOSED';
