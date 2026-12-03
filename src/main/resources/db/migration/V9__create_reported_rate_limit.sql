-- What a Platform last reported of its own Rate Limit (Meta's X-App-Usage, in percent of its rolling hour), and
-- until when the Platform is paused after it refused a call for that Rate Limit. One row per Platform.
CREATE TABLE reported_rate_limit (
    platform_key          TEXT PRIMARY KEY,
    call_count_percent    INT CHECK (call_count_percent >= 0),
    total_time_percent    INT CHECK (total_time_percent >= 0),
    total_cputime_percent INT CHECK (total_cputime_percent >= 0),
    reported_at           TIMESTAMPTZ,
    paused_until          TIMESTAMPTZ,
    CHECK ((call_count_percent IS NULL) = (reported_at IS NULL))
);
