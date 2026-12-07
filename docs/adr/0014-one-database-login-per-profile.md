# One database login per profile, in its own variables

The PRD and tickets #28/#30 say the database username and password come only from `DB_USER_HARVEST` and `DB_PASSWORD_HARVEST`. We use one pair per database instead: `DB_USER_HARVEST_DEV` / `DB_PASSWORD_HARVEST_DEV` (profiles `local` and `dev`, database `harvester_dev`), `DB_USER_HARVEST_TEST` / `DB_PASSWORD_HARVEST_TEST` (`test`, `harvester_test`) and `DB_USER_HARVEST_PROD` / `DB_PASSWORD_HARVEST_PROD` (`prod`, `harvester_prod`). Each profile file names its own pair, and PostgreSQL lets each login open only its own database.

With one shared pair, whatever login happened to be in the shell went to whichever profile was active, so a test run or a `local` session holding the production login would reach production. With a pair per database, keeping environments apart is PostgreSQL's job, not the app's: the wrong profile gets "permission denied for database", and a missing variable stops startup naming it (AGENTS.md, "When something breaks"). Several logins can sit in one shell, as they do in the dev container, without any of them reaching another profile's database.

**Update (#79):** tests no longer use a login. Each test JVM runs on its own throwaway PostgreSQL, which trusts every connection (ADR 0013), so `DB_USER_HARVEST_TEST` / `DB_PASSWORD_HARVEST_TEST` and the `harvester_test` database on the shared server are no longer used, and the rule below no longer applies to the `test` profile. It still holds for `local`, `dev` and `prod`.

Consequences: setting up an environment means setting the pair for its database; copying one profile's login into another's variables defeats the separation and is the mistake it is there to stop. The PRD's single pair is superseded by this decision.
