-- The claim finds QUEUED runs by due_at, so a QUEUED run without one would never be claimed.
ALTER TABLE collection_run ADD CONSTRAINT collection_run_due_if_queued
    CHECK (status <> 'QUEUED' OR due_at IS NOT NULL);

-- A Deletion Log entry carries a confirmation code exactly when a Data Deletion Request was its reason.
ALTER TABLE deletion_log ADD CONSTRAINT deletion_log_confirmation_code_iff_data_deletion_request
    CHECK ((reason = 'DATA_DELETION_REQUEST') = (confirmation_code IS NOT NULL));

-- A Data Deletion Request names at least one Platform: the purge logs one Deletion Log entry for each.
ALTER TABLE data_deletion_request ADD CONSTRAINT data_deletion_request_names_a_platform
    CHECK (cardinality(platform_keys) > 0);
