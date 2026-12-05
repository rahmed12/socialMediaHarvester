-- Brands group the Handles of one real-world organization (GLOSSARY.md). A removed Brand keeps its row.
CREATE TABLE brand (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name       TEXT        NOT NULL CHECK (btrim(name) <> ''),
    created_at TIMESTAMPTZ NOT NULL,
    removed_at TIMESTAMPTZ
);

CREATE UNIQUE INDEX brand_name_key ON brand (lower(name)) WHERE removed_at IS NULL;

-- One account on one Platform, in exactly one Brand. platform_key names a Platform plug-in (no enum, ADR 0004).
-- A removed Handle keeps its row and its data; adding the same account again brings the row back.
CREATE TABLE handle (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    brand_id            BIGINT      NOT NULL REFERENCES brand (id),
    platform_key        TEXT        NOT NULL,
    platform_account_id TEXT        NOT NULL,
    name                TEXT        NOT NULL CHECK (btrim(name) <> ''),
    status              TEXT        NOT NULL CHECK (status IN ('ACTIVE', 'STOPPED', 'REMOVED')),
    created_at          TIMESTAMPTZ NOT NULL,
    CONSTRAINT handle_platform_account_key UNIQUE (platform_key, platform_account_id)
);

CREATE INDEX handle_brand_id_idx ON handle (brand_id);
