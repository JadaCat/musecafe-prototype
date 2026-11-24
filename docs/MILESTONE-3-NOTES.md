# Milestone 3 — Frontend Website Development: notes per phase

Branch `phase-3-frontend`, created from `phase-2-backend` at `77bcd95` (Milestone 2, approved). Architecture,
directory layout and design system: [`FRONTEND-ARCHITECTURE.md`](FRONTEND-ARCHITECTURE.md).

## F1 — Frontend architecture and design system

**Scope delivered.**

* Page-per-screen structure under `src/main/resources/static/`.
* Design tokens and reusable CSS components.
* Shared header, navigation and footer with an auth guard.
* Central API client with 401 handling.
* Branded landing page with a live menu preview.
* Design-system reference page.
* Placeholder pages for the seven journey screens. Their shell, navigation and guard are real; their content comes
  in F2–F4.

**Not in scope (by instruction).** The login, dashboard, menu, cart, checkout, confirmation and history screens
themselves.

**Backend.** No Java production code, configuration or schema changed. The only non-frontend changes:

* a new test class, `StaticFrontendTest`;
* a Node unit-test step in CI;
* documentation.

### Verification

| Check | Result |
|---|---|
| `mvn clean test` (Java 21) | 212 tests in 42 classes, 0 failures/errors/skips (206 before F1 + 6 in `StaticFrontendTest`) |
| `node --test src/test/js/*.test.mjs` | 24/24 pass (API client 16, formatting and session 8) |
| Reference check is effective | Renaming one JS import made `StaticFrontendTest` fail, naming the broken file; reverted |
| Packaged jar on a throwaway DB (`target/demo-f1`) | `/` serves `text/html`, CSS `text/css`, JS `text/javascript`; `/api/menu`, `/health` unchanged; `/menu` still 404 JSON |
| Browser (Chromium, 375 / 768 / 1280px, 9 pages each) | No horizontal overflow, no console errors, shell present on every page |
| Live menu preview | 3 cards from `GET /api/menu` with string money (`$4.50`, `$4.25`, `$3.00`) |
| Menu preview states (route interception) | Server error, network failure, empty menu → error/empty states; "Try again" recovers |
| Navigation | Mobile: menu button opens/closes, `aria-expanded`, Escape closes. Desktop: inline nav, button hidden |
| Auth guard | 5 protected pages redirect to `/login.html?next=<page>` when signed out |
| Shared client against the real API | register → login → `/me` → `/dashboard` succeed; signed-in nav shows Dashboard/Orders/Cart and the greeting |
| 401 handling | Invalid token + authenticated call → session cleared, redirected to `/login.html?next=…&expired=1` |
| Sign out | `POST /api/auth/logout`, session cleared, back to `/` with "Sign in" |
| Keyboard | First Tab shows "Skip to content"; Enter moves focus to `<main>` |
| Contrast (WCAG AA) | Every component text/background pair at least 4.5:1 |
| Development database | `data/musecafedb.mv.db` checksum and timestamp unchanged |

### Defects found and fixed during F1

1. **The mobile menu button showed on desktop.** `.icon-btn { display: inline-flex }` (components.css) loads
   after `.nav-toggle { display: none }` (layout.css) with equal specificity. Fixed with
   `.site-header .nav-toggle`; found by the Playwright check.
2. **Category tags stretched across the whole menu card**, which is a flex column. Fixed with `align-self: flex-start`.
3. **"How it works" wrapped 3 + 1 on desktop.** Fixed with a narrower grid minimum, so it shows 4 across.
4. **Input placeholder contrast was 3.3:1.** Darkened to 5.0:1.
5. **Payment-status labels were first written as `SUCCEEDED`.** The API uses `COMPLETED`, plus `VOIDED`,
   `PARTIALLY_REFUNDED` and `REFUNDED`; corrected against `API-REFERENCE.md` before testing.

### Notes for F2 onwards

* Page modules: `import { initLayout, api } from "../layout.js"`, then `if (initLayout()) { … }`.
* Use `withBusy(button, () => api.…)` for submit buttons. Show `error.message` for 400/409, and an `errorState`
  with retry for load failures.
* After login, `session.save(loginData)`, then `session.update({ displayName })` from `api.me()`, then redirect to
  `safeNext(new URLSearchParams(location.search).get("next"))`.
* The style guide (`/styleguide.html`) is the visual reference for every component.
