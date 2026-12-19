---
name: run-agent-browser
description: "Drive the running app in a real browser with agent-browser: click through a screen and read the DOM back. Use to verify a UI or sign-in change that the tests can't see, to answer a question about a page yourself, or to set up and clean up data in the app instead of asking the person."
---

# Driving the app in a browser

[agent-browser](https://github.com/vercel-labs/agent-browser) is a CLI with one command per action, and it prints its answer on stdout. Use it to **ask the page** rather than the person you're working for. If you haven't looked at a change, you are reporting it on trust.

## Once per machine

```bash
npm install -g agent-browser
agent-browser install
```

## Start the app and sign in

Start the app as AGENTS.md says, `SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run`, and sign in with `HARVESTER_FIRST_ADMIN_*`. On a factory runner the workflow has already started a seeded database and set those variables. Pass the credentials through the shell as variables, so their values never appear in your output:

```bash
agent-browser open http://localhost:8080/login
agent-browser find label "Email" fill "$HARVESTER_FIRST_ADMIN_EMAIL"
agent-browser find label "Password" fill "$HARVESTER_FIRST_ADMIN_PASSWORD"
agent-browser find role button click --name "Sign in"
agent-browser wait '<an element only a signed-in page has>'
```

For a "before", start the base from its own worktree on another port, and open `http://localhost:8081`:

```bash
git worktree add --detach /tmp/base origin/<base>
cd /tmp/base
SPRING_PROFILES_ACTIVE=local PORT=8081 ./mvnw spring-boot:run >/tmp/base.log 2>&1 &
echo $! >/tmp/base.pid
```

Stop a server you started in the background with `kill "$(cat /tmp/base.pid)"` (SIGTERM): a background job of a non-interactive shell ignores Ctrl+C, and a later shell has no `$!`. Start it as one command, as above, so the PID is the server's and not a subshell's that would leave it running.

## Ask the page a yes-or-no question

A screenshot is just pixels. To verify a change you need a yes or a no, so read the DOM:

```bash
agent-browser open <app-url>/<page>
agent-browser wait 'table'

agent-browser get url                                    # where did navigation land?
agent-browser get count 'table tbody tr'                 # how many rows came back?
agent-browser get attr 'nav [aria-current="page"]' href  # which page is highlighted?
agent-browser get text main                              # what does the screen say?
agent-browser errors                                     # did anything throw?
agent-browser console
```

The commands worth knowing are `open`, `click`, `fill`, `find <role|text|label|placeholder> …`, `wait`, `get text|html|attr|count|url`, `is visible|enabled|checked`, `eval`, `snapshot` (the accessibility tree, with refs), `screenshot`, `console`, `errors` and `close`. `agent-browser --help` covers the rest.

## Act in the app yourself

Whatever a person could do by clicking, you do. When a check needs data, such as a user with another role or a record to edit, create it through the screens. Give it an `agent-check` name (`agent-check-viewer@example.test`) so you can find it again. Examples:
- To see what another role sees, add an `agent-check` user with that role, sign out, and sign in as them.
- To see how a screen handles an answer the backend won't give on demand, fake it with `agent-browser network route '<url glob>' --body '<json>'`, then `network unroute`.

Act on one row at a time: find the row, confirm from its name or creation time that you made it, then act on that row. If an action is blocked, narrow it to your own `agent-check` data and try again. Ask the person only when the narrowed action is refused too.

You're done when every `agent-check` item you created is removed, disabled or cancelled, through the same screens. Your report names anything that is left, and why.

## Two things that will bite you

**Screens load their data after they appear.** A screen that draws itself first and then fetches its data can show an empty table for a moment. Before you read anything, `wait` for the element or text the data produces, then read. Waiting a fixed time either flakes or wastes time.

**Vite re-optimizes on the first load** (only on a Vite dev server). On a fresh checkout, the first page load discovers dependencies Vite hasn't pre-bundled. A moment after the response finishes, it forces a full-page reload. Absorb that reload with one throwaway `open` before the real run. Otherwise it lands mid-interaction, and every click after it hits a page that is already navigating away. A production build never does this.

## When to use the smoke tests instead

agent-browser answers one-off questions. Screenshots for a PR are the `pr` skill's job. A check that should run on every build belongs in the project's end-to-end tests.
