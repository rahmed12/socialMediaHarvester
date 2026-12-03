-- Charts read each Post's latest Metric Snapshot per label as of each day (#40).
CREATE INDEX metric_snapshot_post_label_observed_idx ON metric_snapshot (post_id, label, observed_at DESC);

-- The follower chart reads a Handle's Handle Snapshots in time order.
CREATE INDEX handle_snapshot_handle_observed_idx ON handle_snapshot (handle_id, observed_at);
