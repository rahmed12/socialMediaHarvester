-- A disabled user can no longer sign in; the row stays so their past actions stay attributable.
ALTER TABLE user_account ADD COLUMN disabled BOOLEAN NOT NULL DEFAULT FALSE;
