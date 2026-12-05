-- How Authorizations end (#46, ADR 0005). ended_at stays the moment an Authorization stopped working (Expired,
-- Replaced or Revoked); revoked_at is when it became Revoked, which for an Expired one comes days later. The daily
-- purge's Revoked-Authorization rule (#47) reads it.
ALTER TABLE handle_authorization ADD COLUMN revoked_at TIMESTAMPTZ;

UPDATE handle_authorization SET revoked_at = ended_at WHERE state = 'REVOKED';

ALTER TABLE handle_authorization
    ADD CONSTRAINT handle_authorization_revoked_at_check CHECK ((state = 'REVOKED') = (revoked_at IS NOT NULL));

-- The Expired -> Revoked check looks only at Expired Authorizations.
CREATE INDEX handle_authorization_expired_idx ON handle_authorization (ended_at) WHERE state = 'EXPIRED';

-- A new kind of alert: an Authorization became Expired (closed once it is reconnected or Revoked).
ALTER TABLE alert DROP CONSTRAINT alert_kind_check;
ALTER TABLE alert
    ADD CONSTRAINT alert_kind_check CHECK (kind IN ('FAILED_RUN', 'STOPPED_HANDLE', 'STALE_HANDLE',
                                                    'RATE_LIMIT_PRESSURE', 'PURGE_FAILED', 'PURGE_MISSED',
                                                    'EXPIRED_AUTHORIZATION'));
