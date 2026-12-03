-- When a Collection Run last used an Authorization's tokens successfully (#45).
ALTER TABLE handle_authorization ADD COLUMN last_verified_at TIMESTAMPTZ;

-- The Authorization a Raw Payload was fetched with: an Authorized Handle's Public Data read with the owner's token,
-- and all Private Data. A purge after a Revoked Authorization finds what was fetched under it here.
ALTER TABLE raw_payload ADD COLUMN authorization_id BIGINT REFERENCES handle_authorization (id);
ALTER TABLE raw_payload
    ADD CONSTRAINT raw_payload_private_has_authorization CHECK (label = 'PUBLIC' OR authorization_id IS NOT NULL);
CREATE INDEX raw_payload_authorization_id_idx ON raw_payload (authorization_id);

-- A Private Metric Snapshot points at the Authorization its Raw Payload was fetched with.
ALTER TABLE metric_snapshot ADD COLUMN authorization_id BIGINT REFERENCES handle_authorization (id);
ALTER TABLE metric_snapshot
    ADD CONSTRAINT metric_snapshot_private_has_authorization CHECK (label = 'PUBLIC' OR authorization_id IS NOT NULL);
CREATE INDEX metric_snapshot_authorization_id_idx ON metric_snapshot (authorization_id);
