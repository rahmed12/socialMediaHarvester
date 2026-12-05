-- Re-running the Normalizer (ADR 0003) walks a Handle's or a Platform's Raw Payloads and finds the rows derived
-- from each one: the Post whose latest it is and the snapshots it gave.
CREATE INDEX raw_payload_handle_id_idx ON raw_payload (handle_id, id);
CREATE INDEX raw_payload_platform_key_id_idx ON raw_payload (platform_key, id);
CREATE INDEX post_latest_raw_payload_id_idx ON post (latest_raw_payload_id);
CREATE INDEX metric_snapshot_raw_payload_id_idx ON metric_snapshot (raw_payload_id);
CREATE INDEX handle_snapshot_raw_payload_id_idx ON handle_snapshot (raw_payload_id);
