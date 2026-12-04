# Social Media Harvester

## Verification checks

Run these checks in this order:

1. `./mvnw test -Dtest=LayerBoundariesTest -Dskip.npm`: layer boundaries, the Java `lint:boundaries`. Fast, needs no database.
2. While iterating, after each change: `./mvnw test -Dtest=<Class> -Dskip.npm`, only the test class for the code being changed. After deleting or renaming a file, add `clean`: Maven leaves the old copy of a resource (a YAML file, a template, a migration) in `target/classes`, so tests still see it. If compile errors appear in files you didn't touch, rerun with `clean`: they usually come from stale classes left in `target/` by an earlier build. Whenever you add `clean`, drop `-Dskip.npm`: `clean` deletes the built React app, and without it the tests that serve the React page fail though the code is fine.
3. `./mvnw clean verify`, which compiles, builds the React app, and runs every Java and frontend test with BlockHound. Run it without `-q`, then read the pass/fail counts with `scripts/test-summary`. A subagent in a worktree skips this step. The main session runs it after merging each worktree, one merge at a time, on the branch it merged into, so a failure points to the worktree just merged. When you change code without a subagent, run it once before you report the change as complete. Run it in a worktree on `/fastbuild`, not the main checkout, which sits on a slow Windows mount: `git worktree add --detach /fastbuild/socialMediaHarvester/<name> <branch>` (`--detach` works even when the main checkout has that branch checked out). Remove it afterwards with `git worktree remove`, not `worktree-remove.sh`, which is for agents' worktrees and deletes their branch.

### Building in a worktree

Start every subagent that builds or runs tests in its own worktree (`isolation: "worktree"`). It runs checks 1–2 only: `LayerBoundariesTest` and the test classes for its own change. In this dev container a `WorktreeCreate` hook puts worktrees on `/fastbuild`. When the agent finishes, move its commit onto the issue branch, then remove its worktree with `worktree-remove.sh`: Claude Code leaves finished agents' worktrees behind. The hook scripts and their setup are in `/workspaces/audiobook-ai-docker-image/myProjects/devcontainer-config/`.

### Seeing the app run

`SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run`, then `curl localhost:8080/actuator/health`. Sign in as the first Admin to check a sign-in or UI change yourself instead of asking the person you're working for.

## When something breaks

| Symptom | Cause |
| --- | --- |
| `BlockingOperationError` in a test | A blocking call on a reactive thread, usually in main code: move that work to `Schedulers.boundedElastic()`. If the stack shows safe framework or library code, allow-list that one method in `support.BlockHoundAllowList` with a comment saying why. Keep BlockHound enabled. |
| `LayerBoundariesTest` fails | A class sits outside the package of its responsibility, or uses a package its row in the CODING_STANDARDS.md dependency table forbids. Move the class to the package that matches what it does, or call through the layer in between (controller → service → repository). Renaming it or moving it into `config` only hides the problem. |
| Flyway "checksum mismatch" at startup | An applied `V*__*.sql` was edited, comments included. Restore it and put the change in a new migration. |
| Startup: "Environment variable DB_..._HARVEST_<X> is not set", or PostgreSQL "permission denied for database" | Each profile has its own login, and PostgreSQL lets it open only that profile's database. Ask the person you're working for to set the missing variable; another profile's login will not work, and copying it in is the mistake this separation is there to stop. |
| React change missing from the running app | Maven builds `frontend/` into the jar at `process-resources`; restart through `./mvnw`. |
