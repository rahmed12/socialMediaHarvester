# Building a spec

Part of [the software factory](software-factory.md).

`agent-implement-spec.yml` reads each spec's facts from GitHub, and `.sandcastle/agent-workflows/decide/` answers with the spec's next step and its reason, which the run's page shows for every spec it looked at.

- **Which specs**: the cron, and the Run button with its spec field left blank, look at every open spec labelled `agent:implement-spec`, so a spec whose chain was lost carries on from its branch. A label, the chain, or the button given a number works that one spec.
- **Which ticket**: the first open one in sub-issue order with no open "blocked by" issue. Tickets labelled `ready-for-human` or `needs-a-human` are skipped; take `needs-a-human` off to put a ticket back in line. A ticket you reopen is built again.
- **A lost run**: a ticket whose commits reached the branch but whose run ended before closing it is closed by the next run instead of rebuilt. If it carries `needs-a-human`, it waits for the label to come off, then is closed.
- **Failures**: a failed or cancelled job ends at `needs-a-human` and a comment saying which step stopped, on the ticket it was building, or else on the spec. A spec's is posted once: a spec that carries the label already gets no second one.
- **Writing the tickets**: `agent:creating-tickets` is on the spec while the factory writes them, and nothing of the spec is built while it is on. A run that fails leaves it on, with a comment saying what was created; tidy up and take the label off.
- **Stops**: a spec with open tickets none of which can be built, more sub-issues than the factory reads, a pull request closed without merging, or every ticket closed and nothing on its branch gets a comment saying why and what to do. It is posted once, and again only when its reason changes.
- **By hand or by the factory, never both**: the local `/implement-spec` stops when the spec carries `agent:implement-spec`, and otherwise puts `agent:in-progress` on the spec. The factory skips a spec carrying that label, and says so on the spec once. Those two steps (1 and 9) of `.agents/skills/implement-spec/SKILL.md` are a local edit to a skill from mattpocock/skills: `npx skills update` overwrites them, so re-apply them after an update, as #165 did with the other local edits.
- **Reviewing a merged pull request**: `/code-review` with its number compares it with the commit it started from. That paragraph, "A merged pull request" in step 1 of `.agents/skills/code-review/SKILL.md`, is a local edit too: re-apply it after `npx skills update`.
