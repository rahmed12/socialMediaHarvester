-- A short-lived link, scoped to one Brand, that lets an account owner grant Authorizations (GLOSSARY.md).
-- The token is the part of the link that opens it; a cancelled or expired link keeps its row.
CREATE TABLE connect_link (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    token        TEXT        NOT NULL UNIQUE,
    brand_id     BIGINT      NOT NULL REFERENCES brand (id),
    created_at   TIMESTAMPTZ NOT NULL,
    expires_at   TIMESTAMPTZ NOT NULL,
    cancelled_at TIMESTAMPTZ,
    CHECK (expires_at > created_at)
);

CREATE INDEX connect_link_brand_id_idx ON connect_link (brand_id);

-- An owner's grant to read Private Data for one Handle (ADR 0005). Each grant is a new row; a Handle has at most
-- one Active one. Tokens are AES-GCM encrypted by the app and wiped when the Authorization is Revoked or Replaced.
-- connect_link_id is the Connect Link it was granted through, so staff can see when that link's Brand is not
-- the Handle's.
CREATE TABLE handle_authorization (
    id                      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    handle_id               BIGINT      NOT NULL REFERENCES handle (id),
    state                   TEXT        NOT NULL CHECK (state IN ('ACTIVE', 'EXPIRED', 'REVOKED', 'REPLACED')),
    granted_by_user_id      TEXT        NOT NULL,
    granted_by_name         TEXT        NOT NULL,
    granted_at              TIMESTAMPTZ NOT NULL,
    ended_at                TIMESTAMPTZ,
    connect_link_id         BIGINT REFERENCES connect_link (id),
    access_token            BYTEA,
    refresh_token           BYTEA,
    access_token_expires_at TIMESTAMPTZ,
    CHECK ((state = 'ACTIVE') = (ended_at IS NULL)),
    CHECK (state IN ('ACTIVE', 'EXPIRED') OR (access_token IS NULL AND refresh_token IS NULL))
);

CREATE UNIQUE INDEX handle_authorization_one_active_idx ON handle_authorization (handle_id) WHERE state = 'ACTIVE';
CREATE INDEX handle_authorization_connect_link_id_idx ON handle_authorization (connect_link_id);
