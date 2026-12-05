-- An Admin's Disconnect of a Meta Authorization keeps its token sealed, so it can be turned back on (#27, ADR 0005).
-- A Revoked Authorization may now hold tokens; a Replaced one still may not.
ALTER TABLE handle_authorization DROP CONSTRAINT handle_authorization_check1;
ALTER TABLE handle_authorization
    ADD CONSTRAINT handle_authorization_replaced_has_no_tokens_check
        CHECK (state <> 'REPLACED' OR (access_token IS NULL AND refresh_token IS NULL));
