-- A Meta Data Deletion Request (GLOSSARY.md, #50): Meta asks on a person's behalf, we revoke every Authorization that
-- person granted and answer with the confirmation code; the next daily purge (ADR 0009) deletes the Private Data
-- fetched under those Authorizations and records which purge did it. platform_keys are the Platforms whose Platform
-- Login checked Meta's signature, so the purge logs one Deletion Log entry for each, even when it deletes nothing.
CREATE TABLE data_deletion_request (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    confirmation_code TEXT        NOT NULL UNIQUE,
    platform_keys     TEXT[]      NOT NULL,
    requested_at      TIMESTAMPTZ NOT NULL,
    purge_run_id      BIGINT      REFERENCES purge_run (id),
    completed_at      TIMESTAMPTZ,
    CHECK ((purge_run_id IS NULL) = (completed_at IS NULL))
);

CREATE INDEX data_deletion_request_pending_idx ON data_deletion_request (requested_at) WHERE completed_at IS NULL;

-- The Authorizations the request covers: the person's at the time it arrived. A later grant by the same person is
-- not covered.
CREATE TABLE data_deletion_request_authorization (
    data_deletion_request_id BIGINT NOT NULL REFERENCES data_deletion_request (id),
    authorization_id         BIGINT NOT NULL REFERENCES handle_authorization (id),
    PRIMARY KEY (data_deletion_request_id, authorization_id)
);

-- The Deletion Log names a Data Deletion Request as its own scope and reason.
ALTER TABLE deletion_log DROP CONSTRAINT deletion_log_scope_check;
ALTER TABLE deletion_log ADD CONSTRAINT deletion_log_scope_check
    CHECK (scope IN ('PLATFORM', 'PLAIN_HANDLES', 'REVOKED_AUTHORIZATIONS', 'PERSONS_AUTHORIZATIONS'));
ALTER TABLE deletion_log DROP CONSTRAINT deletion_log_reason_check;
ALTER TABLE deletion_log ADD CONSTRAINT deletion_log_reason_check
    CHECK (reason IN ('RAW_PAYLOAD_AGE', 'NORMALIZED_DATA_AGE', 'PLAIN_HANDLE_AGE', 'UNAVAILABLE_POSTS',
                      'WHOLE_PLATFORM_PURGE', 'REVOKED_AUTHORIZATION', 'DATA_DELETION_REQUEST'));
