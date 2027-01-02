-- Facebook and Instagram each have their own reported Rate Limit now (ADR 0022); the one they shared, "meta", goes.
DELETE FROM reported_rate_limit WHERE rate_limit = 'meta';
