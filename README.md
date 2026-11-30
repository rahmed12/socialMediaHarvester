# Social Media Harvester

Collects posts and engagement data from social media Platforms for tracked Handles. Terms: [GLOSSARY.md](GLOSSARY.md). Decisions: [docs/adr/](docs/adr/).

## Run

Choose a profile with `SPRING_PROFILES_ACTIVE`. There is no default: without one, startup stops and says so.

| Profile | Database | Login variables |
| --- | --- | --- |
| `local` | `harvester_dev`, application logging at DEBUG | `DB_USER_HARVEST_DEV`, `DB_PASSWORD_HARVEST_DEV` |
| `dev` | `harvester_dev` | `DB_USER_HARVEST_DEV`, `DB_PASSWORD_HARVEST_DEV` |
| `prod` | `harvester_prod` | `DB_USER_HARVEST_PROD`, `DB_PASSWORD_HARVEST_PROD` |
| `test` | `harvester_test`, used by the tests only (`@ActiveProfiles("test")`) | `DB_USER_HARVEST_TEST`, `DB_PASSWORD_HARVEST_TEST` |

Each profile file (`application-<profile>.yml`) names its database host, port and name, and the variables holding its login. In PostgreSQL each login may connect only to its own database (`REVOKE CONNECT ... FROM PUBLIC`), so a profile paired with the wrong login or database fails at sign-in.

Environment variables:

| Variable | Required | Purpose |
| --- | --- | --- |
| The active profile's login variables (above) | always | Database login for both R2DBC and Flyway; startup names a missing one |
| `HARVESTER_FIRST_ADMIN_EMAIL`, `HARVESTER_FIRST_ADMIN_PASSWORD` | when the database has no user accounts | The first Admin, created at startup |
| `PORT` | no (8080) | HTTP port |
| `HARVESTER_FIRST_ADMIN_STARTUP_TIMEOUT` | no (`1m`) | How long startup waits for the first Admin to be saved |
| `APP_LOG_LEVEL` | no (INFO; DEBUG in `local`) | Log level of the application's own code |

```sh
SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run
```

Tests: `./mvnw clean test` (runs the frontend tests too; needs `DB_USER_HARVEST_TEST` / `DB_PASSWORD_HARVEST_TEST` and touches only `harvester_test`).
