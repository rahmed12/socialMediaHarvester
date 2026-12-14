# One database login per profile, in its own variables

The PRD and tickets #28/#30 say the database username and password come only from `DB_USER_HARVEST` and `DB_PASSWORD_HARVEST`. We use one pair per database instead, `DB_USER_HARVEST_<PROFILE>` / `DB_PASSWORD_HARVEST_<PROFILE>`, each profile names its own pair, and PostgreSQL lets each login open only its own database. This supersedes the PRD's single pair.

With one shared pair, whatever login happened to be in the shell went to whichever profile was active, so a test run or a `local` session holding the production login would reach production. With a pair per database, keeping environments apart is PostgreSQL's job, not the app's: the wrong profile gets "permission denied for database", and a missing variable stops startup naming it. Several logins can sit in one shell, as they do in the dev container, without any of them reaching another profile's database. Copying one profile's login into another's variables defeats the separation and is the mistake it is there to stop.

The tests keep their own pair although each test JVM now runs on its own throwaway PostgreSQL (ADR 0013): that server is made with the test login and checks its password, so the tests sign in as the app does everywhere else.
