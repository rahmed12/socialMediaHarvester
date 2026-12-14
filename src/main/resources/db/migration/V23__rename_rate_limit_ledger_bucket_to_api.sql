-- "Bucket" said nothing about what a ledger row counts: it is the API whose Rate Limit it is (GLOSSARY.md).
-- The primary key follows the renamed column.
ALTER TABLE rate_limit_ledger RENAME COLUMN bucket TO api;
