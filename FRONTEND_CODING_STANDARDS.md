# Frontend coding standards

The judgement calls every change to the browser app (`frontend/`) and its smoke tests (`smoke/`) follows, checked in review. The rules every change follows, frontend or backend, are in [CODING_STANDARDS.md](CODING_STANDARDS.md). When a test or tool checks a rule, the rule leaves this file.

## Dependencies

- The app takes no UI framework or library as a dependency: no React, Preact, Vue or the like, no Tailwind CSS or other CSS framework, no three.js, d3js or other graphics or charting library. When the app needs a piece of what such a library does, re-implement just that piece in the app, small and tested. Framework libraries bring bloat and bugs the app then inherits, and their upgrades break code that didn't change.
- The screens are built on the app's own UI runtime in `frontend/src/ui/` (JSX that builds DOM nodes, component state, effects, routing). A missing feature is added there, with its own tests, rather than worked around in a screen or pulled in from a package.
- Build and test tools (Vite, TypeScript, Vitest, jsdom, Testing Library's framework-free DOM helpers) are allowed, since none of them ships to the browser.

## TypeScript

- The app is TypeScript, and the type check runs in the build. `any` and `@ts-ignore` need a comment saying why the type can't be expressed.

## Page text and security

- Page text goes through the UI runtime's JSX, which puts strings into the page as text, never as HTML. `innerHTML`, `outerHTML`, `insertAdjacentHTML` and `document.write` are never used with request, URL or database data.
- URL attributes (`href`, `src`, `action`, `formaction`, `xlink:href`) keep only http, https, mailto and relative URLs; the UI runtime drops any other scheme, such as a stored `javascript:` link, and never writes lowercase `onclick`-style attributes.
- Every data-changing request goes through `api` `send`, which carries the session's CSRF token from `/api/csrf`. No screen calls `fetch` for a change itself.
- A page, sidebar item or control is shown by a permission from `/api/me` (`pages.tsx` gives each page its permission), never by a role name or a ranking of roles. The server decides which permissions a role has and checks them on every request; the app's check only decides what to show, and a refused request is still handled as a failure (ADR 0016).
- An API failure is read as the backend's problem body (RFC 9457) and shown to the user in an element with the `error` class; the app never shows a stack trace or raw response.

## Styling

- Styles are plain hand-written CSS, shared by every screen. A screen adds class names, not inline styles, so the look stays in one place.

## Tests

- Each screen has Vitest tests for what the user sees and does, found through roles, labels and text as a user would, not through the component's internals. A test checks a class name only when the class is what it is about, such as a status chip's colour.
- A new screen or role-gated action gets a row in `smoke/tests/roles.js`.
