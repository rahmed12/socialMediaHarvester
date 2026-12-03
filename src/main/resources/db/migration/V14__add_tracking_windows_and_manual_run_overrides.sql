-- A Handle's own Tracking Window in days; NULL follows its Platform's default (default-tracking-window-days).
ALTER TABLE handle ADD COLUMN tracking_window_days INT CHECK (tracking_window_days > 0);

-- A Manual Run's Tracking Window Override: the run then reads that many days instead of its Handle's window.
ALTER TABLE collection_run ADD COLUMN override_days INT CHECK (override_days > 0);
ALTER TABLE collection_run ADD CONSTRAINT collection_run_override_only_on_manual_runs
    CHECK (override_days IS NULL OR (kind = 'MANUAL' AND tracking_window_days = override_days));

-- At most one waiting Manual Run per Handle, beside its one waiting regular run.
CREATE UNIQUE INDEX collection_run_one_waiting_manual_key ON collection_run (handle_id)
    WHERE status = 'QUEUED' AND kind = 'MANUAL';
