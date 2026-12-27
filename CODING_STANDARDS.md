# Coding standards

The judgement calls every change follows, checked in review. Read this file, then the standards for the side you change; a change to both sides follows both. When a test or tool checks a rule, the rule leaves these files.

| You change | Also read |
| --- | --- |
| `frontend/`, `smoke/` | [FRONTEND_CODING_STANDARDS.md](FRONTEND_CODING_STANDARDS.md) |
| `src/`, `pom.xml`, `build-tools/` | [BACKEND_CODING_STANDARDS.md](BACKEND_CODING_STANDARDS.md) |

## Naming

Use the terms in the project glossary ([GLOSSARY.md](GLOSSARY.md)) and none of its _Avoid_ words.

A name claims no more than the thing does or covers, in code, workflows and labels alike, so a reader who trusts the name is not misled: a method named `refreshAllPosts` that refreshes only Tracked Posts misleads. This is "avoid disinformation" from "Meaningful Names" in Robert C. Martin's _Clean Code_, ch. 2.

## Frameworks

Use the documented mechanism of the framework or library, or what most projects do for the problem, before designing your own; this holds for workflows and tooling as much as for code. A custom one carries a comment naming the standard one and why it doesn't fit.

## Values in code

- A value whose meaning isn't obvious, or that several places must agree on, is a named constant. Equal values with different meanings stay separate.
- A value that differs by environment, or that someone may tune in production, is a setting.
- A test sets up its input from the code's constants and settings, and writes out the result it expects.
- Test data is made up, never copied from the live project. A helper fills in the defaults, and the test names what matters to it by role (`BLOCKED_TICKET`).

## Data and change

- **Make wrong combinations impossible.** Give each state its own type holding only that state's data (a sealed interface, a tagged union), not one type whose flags and empty fields can contradict each other.
- **Check data once, where it enters.** Validate and convert it at the edge (a request, a Platform's answer, a file, a setting) into a type the rest of the code can trust, and don't check it again inside. Database constraints still guard what is stored.
- **Replace, don't keep both.** A new way of doing something moves every caller and deletes the old way in the same change. An old way that has to stay for now names the ticket that removes it.

## Comments

Make the code say what it does. When a comment explains *what* or *how*, rename and extract (a well-named variable, method or constant) until the comment is unnecessary, then delete it. This is the Comments smell in Fowler's _Refactoring_, ch. 3: a comment that compensates for unclear code.

A comment earns its place only for a *why* the code cannot express: a constraint from outside the code, such as a framework quirk or a reason a call must stay blocking. When the why is a design decision with alternatives and trade-offs, it belongs in an ADR in `docs/adr/`, and the comment is one line pointing to it (`// Blocks once at startup: ADR 0012.`).

**Say it once, where it's needed.** Guidance goes where the reader meets the problem: an error message that names the fix, a failing test, a one-line why beside the code. A doc line is for what none of those can carry, and never repeats a test, a message or another doc; a line that does is a review finding.

The factory workflows, `.github/workflows/agent-*.yml`, are exempt from the two-line limit (`CommentLengthRules`): they explain their triggers, tokens and trust boundaries in long header comments, and GitHub reads each workflow as one file that cannot point into code. Those comments still say why, never what or how.

## Tests

**A test has to be able to fail.** A test is only proof once it has failed for the reason it exists. A check that two paths agree needs input on which the feature changes something. In review, ask: if this feature did nothing, or did it wrong, which test goes red?

**A test leaves the checkout alone.** A test that needs broken or changed files works in a copy, never on tracked files it restores afterwards, because a killed run skips the restore. Tests pass in any order.
