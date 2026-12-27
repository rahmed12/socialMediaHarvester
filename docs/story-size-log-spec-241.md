# Story size log: spec #241's tickets

Rows kept apart from [the story size log](story-size-log.md) to keep each file small enough for an agent to read whole. The columns are explained there. The same for every row:

- **PR**: #258, one pull request for all ten tickets: 63 files, +4672 / −639. The spec was estimated at 13 points, its tickets at 32, and they came to ~46.
- **Main-session peak context**: ~165k for the session that built them, ~70k for a second review, and ~222k for the one that reviewed #258 and ran the trials.
- **Mutants**: 0, as the factory is workflows, prompts and TypeScript, with no main Java. Its own tests are `npm test --prefix .sandcastle`.
- **Files / lines changed**: the ticket's own commits, added up; review fixes are not in them.
- **Subagents** are each agent's peak context, and not counted in the main sessions'. Besides the implementers below: first review ~236k + ~236k, fixers ~241k and ~245k, a merger ~80k; the review of #247 to #249 ~157k + ~230k; the review of #258 ~241k + ~250k; the trials ~121k and ~88k.
- **Seen live**: two trials of four text files each, #259 with the factory and #264 with `/implement-spec`. Not seen: a merged final pull request closing its spec, and any run on real code. Spec #281 replaces how the steps are connected.

| Story | Closed | Story points | Acceptance criteria | Files / lines changed | Notes |
|---|---|---|---|---|---|
| #247 A small pull request into a spec's branch is reviewed, tested and merged there by itself | 2026-12-26 | 5 estimated, ~5 actual | 7 | 15 files, +302 / −65 | Implementer ~187k. |
| #248 The factory builds each ticket of a spec as its own small pull request | 2026-12-26 | 5 estimated, ~8 actual | 7 | 15 files, +491 / −277 | Implementer ~222k, past the ~200k mark. |
| #249 A reopened ticket is fixed once, and a small pull request I close is left alone | 2026-12-26 | 3 estimated, ~3 actual | 4 | 6 files, +199 / −33 | Implementer ~109k. In the trial the reopened ticket waited over four hours for the timer. |
| #250 The final pull request is ready only when everything of the spec is done | 2026-12-26 | 5 estimated, ~8 actual | 7 | 22 files, +805 / −96 | Implementer ~262k, the largest. Its `pull_request_target` trigger turned out to fail at startup on this public repository. |
| #251 A failed CI run on the final pull request is fixed in a small pull request | 2026-12-26 | 3 estimated, ~8 actual | 5 | 16 files, +920 / −26 | Implementer ~243k. A workflow of its own, the most lines of any ticket. |
| #252 The factory merges the final pull request when every ticket is tiny and safe | 2026-12-26 | 3 estimated, ~5 actual | 7 | 11 files, +483 / −59 | Implementer ~149k. |
| #253 Every fix starts with a failing test and reaches everything that uses the changed code | 2026-12-26 | 2 estimated, ~2 actual | 4 | 5 files, +45 / −1 | Implementer ~116k. |
| #254 `/implement-spec` builds each ticket as its own small pull request | 2026-12-26 | 3 estimated, ~3 actual | 7 | 5 files, +124 / −15 | Implementer ~136k. |
| #255 `/code-review` works on a pull request that is already merged | 2026-12-26 | 1 estimated, ~1 actual | 3 | 2 files, +10 / −0 | Implementer ~64k. |
| #256 The factory's documents describe the new flow | 2026-12-26 | 2 estimated, ~3 actual | 3 | 13 files, +166 / −64 | Implementer ~204k. |
