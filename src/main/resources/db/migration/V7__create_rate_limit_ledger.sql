-- The app's own count of a Platform's Rate Limit units (GLOSSARY.md), one row per quota bucket per day. The day
-- is the Platform's own: YouTube's starts at midnight Pacific. A charge that would pass the limit is refused and
-- not written.
CREATE TABLE rate_limit_ledger (
    platform_key TEXT NOT NULL,
    bucket       TEXT NOT NULL,
    ledger_day   DATE NOT NULL,
    units_used   INT  NOT NULL CHECK (units_used >= 0),
    PRIMARY KEY (platform_key, bucket, ledger_day)
);
