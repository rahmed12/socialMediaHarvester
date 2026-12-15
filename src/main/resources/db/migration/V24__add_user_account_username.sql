-- The name the harvester shows for a user account (GLOSSARY.md): 1 to 30 letters, digits, ".", "-" or "_",
-- unique in any capitals like the email. Existing accounts get a starting username from their email: the part
-- before "@" with other characters removed, cut to 30, "user" if nothing is left, and the lowest number from 2
-- upwards added when that name is already taken.
ALTER TABLE user_account ADD COLUMN username TEXT;

DO $$
DECLARE
    account   RECORD;
    base      TEXT;
    candidate TEXT;
    suffix    INT;
BEGIN
    FOR account IN SELECT id, email FROM user_account ORDER BY id LOOP
        base := left(regexp_replace(split_part(account.email, '@', 1), '[^A-Za-z0-9._-]', '', 'g'), 30);
        IF base = '' THEN
            base := 'user';
        END IF;
        candidate := base;
        suffix := 2;
        WHILE EXISTS (SELECT 1 FROM user_account WHERE lower(username) = lower(candidate)) LOOP
            candidate := left(base, 30 - length(suffix::TEXT)) || suffix;
            suffix := suffix + 1;
        END LOOP;
        UPDATE user_account SET username = candidate WHERE id = account.id;
    END LOOP;
END
$$;

ALTER TABLE user_account ALTER COLUMN username SET NOT NULL;

CREATE UNIQUE INDEX user_account_username_key ON user_account (lower(username));
