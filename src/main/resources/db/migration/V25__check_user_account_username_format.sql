-- The database refuses a username that breaks the rule (GLOSSARY.md): 1 to 30 letters, digits, ".", "-" or "_".
-- The application checks it too; this check stops any write that skips it. V24's starting usernames already fit.
ALTER TABLE user_account
    ADD CONSTRAINT user_account_username_format
        CHECK (username ~ '^[A-Za-z0-9._-]{1,30}$');
