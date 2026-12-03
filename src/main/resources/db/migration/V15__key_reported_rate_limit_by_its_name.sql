-- A reported Rate Limit is keyed by its name, not by one Platform: Instagram and Facebook both count against
-- Meta's app-wide Rate Limit, named "meta" in their settings files. Instagram's state so far becomes Meta's.
ALTER TABLE reported_rate_limit RENAME COLUMN platform_key TO rate_limit;
UPDATE reported_rate_limit SET rate_limit = 'meta' WHERE rate_limit = 'instagram';
