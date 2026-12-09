# Known limitations and defects (Milestone 5, Phase T2)

This document keeps three kinds of finding apart:

* **Defects:** behaviour that is wrong compared with the intended design.
* **Known limitations:** deliberate scope or design boundaries, or differences that are documented but not failures
  of a functional test case.
* **Test-coverage limitations.**

Apart from DEF-T2-01, whose correction was approved and applied (front end only, `pages/cart.js`), nothing in this
document was changed in the application.

## Defects

### DEF-T2-01 — The + button stays enabled after typing the maximum quantity (99)

**Status: Resolved.** It was found in the original T2 execution, its correction was approved, and the fix was
verified in the post-fix run. The original observation is kept below.

| | |
|---|---|
| Found by | `coverage-gaps.e2e.mjs`, TC-06, at all three screen sizes (original execution, `logs/browser-coverage-gaps.log`) |
| Severity | Low: a user-interface state defect. The 99-unit limit was still enforced: pressing + sent no request and showed an "at most 99" explanation, and the server refuses a 100th unit (400, "A cart line can hold at most 99…") |
| Original observation | In the cart, type 99 in a line's quantity field and press Enter. After the server confirmed ("quantity updated to 99"), the + button for that line was still enabled. Reaching 99 with the + button, or reloading the page, correctly disabled it. Screenshot: `screenshots/TC-06-DEF-T2-01-before-fix-desktop.png` |
| Original hypothesis (T2 report) | Duplicate processing of one Enter press (keydown and `change`) running the busy/un-busy bookkeeping out of step with the re-render |
| **Confirmed root cause** | Not a duplicate request: exactly one PUT was sent. An instrumented trace (cart page, Chromium) showed this sequence. (1) Enter starts an update: the page marks its controls busy and sends one PUT. (2) When the server answers, the page clears the busy state and re-renders the cart from the response. Removing the old, focused and edited quantity field during the re-render makes the browser fire that field's `change` event **synchronously, mid-render**, while the field is still attached and the cart is no longer busy. (3) That event started a second, overlapping update cycle. Its busy step ran on the outgoing controls; its update found nothing to send (99 already matched the new cart); then its un-busy step ran on the **newly rendered** controls. `setBusy(false)` treated a control with no saved state as enabled, so it switched the new + on. The same overlap could re-enable + on an unavailable line after a typed change; the regression checks confirmed this against the original code |
| **Correction** | `src/main/resources/static/js/pages/cart.js` only. (a) A page-level `acting` flag spans the whole change, including its re-render, so a typed commit or click that arrives meanwhile is ignored (`act` now wraps the existing logic, renamed `applyChange`, in a `try`/`finally`). (b) `setBusy(false)` restores only controls that `setBusy(true)` disabled (those carrying its saved marker); freshly rendered controls keep the state the server's cart gave them. No back-end change; the 1–99 rule is unchanged |
| **Regression tests** | TC-06 in `coverage-gaps.e2e.mjs`, at three sizes: 99 by typing disables +; + at 99 sends nothing; − re-enables +; repeated Enter sends one update; rapid typed and clicked changes leave every control matching the server; keyboard + and −; + stays disabled on an unavailable line after a typed change. Against the original code these failed 7 checks (`logs/post-fix/browser-coverage-gaps-against-unfixed-code.log`) |
| **Verification** | Post-fix run on 2026-11-24, 18:04–18:09 UTC: coverage-gaps 60/60, all nine browser suites 845/845, Java 219/219, Node 140/140 (`logs/post-fix/`). Screenshot `screenshots/TC-06-cart-at-99-after-fix-desktop.png` shows + disabled at 99 |
| Affected test case | TC-06: **Partially passed** in the original execution, **Pass** after the fix |

No other defects were found in T2.

## Known limitations (not failures)

| ID | Limitation | Detail and evidence |
|---|---|---|
| L-01 | **Back-end and front-end validation differ** | The API (`POST /api/accounts`) requires only non-blank e-mail, password and names, and an unused e-mail. It accepted a 1-character password and a malformed e-mail (201); blank values are refused (400). The website enforces an e-mail format and 8–128 character passwords before sending. Evidence: `logs/browser-coverage-gaps.log` "TC-01 … (observation)". A client that bypasses the website could create weak passwords |
| L-02 | **Browser coverage** | All browser tests run in Chromium 158 (headless) only, at three emulated sizes. Firefox, Safari/WebKit and real mobile devices were not tested. The browser tests run locally, not in GitHub Actions (which runs the Java and Node suites) |
| L-03 | **In-memory sessions** | Sessions live in server memory, last 30 minutes and are lost on restart; there is no refresh token. Verified: an expired session and a pre-restart session are both refused (401) and the website asks the customer to sign in again (TC-03, TC-17) |
| L-04 | **Pending payments can't be resolved through the website** | A `tok_error` payment stays `PAYMENT_PENDING`. Resolution is a staff service operation (`PaymentService.resolvePendingCardPayment`) with no HTTP endpoint, by design. The website explains this and never retries (TC-12) |
| L-05 | **Checkout recovery is per browser tab** | The unfinished checkout attempt and its idempotency key are kept in `sessionStorage`, so recovery is offered in the same tab (refresh and navigation included), not in another tab. Viewing the order or retrying from the original tab is always safe (TC-13) |
| L-06 | **The menu hides unavailable items** | `GET /api/menu` lists orderable items only, so the menu page shows an unavailable item as unavailable only when it becomes unavailable after the page loaded (or if the API ever returns `orderable: false`). Otherwise the item is simply absent (TC-19) |
| L-07 | **No staff interface** | Staff accounts can't be created or managed through the website. Tests create one through the service layer (Java) or by changing a role in the throwaway database (browser) (TC-16) |
| L-08 | **Simulated payments only** | There is no real payment gateway; demonstration tokens only, and card numbers are rejected (TC-09) |
| L-09 | **No paging or filtering in order history** | `GET /api/orders` returns the whole history, newest first (TC-14) |
| L-10 | **Times have no time zone** | Order times are server-local and shown as sent |

## Test-coverage limitations

| ID | Limitation |
|---|---|
| C-01 | **No manual execution has been recorded.** Six manual scripts are prepared ([`manual-test-checklist.md`](manual-test-checklist.md)) for a human tester *(Update, 8 Dec 2026: Jada Rivera executed parts of M-01 and M-03–M-06 manually in Safari on macOS; M-02 was not executed manually. One defect, DEF-M-01, was found. See [`manual-safari/`](manual-safari/README.md).)* |
| DEF-M-01 | **Fixed and verified (9 Dec 2026).** Found in manual Safari testing (8 Dec 2026): the collapsed-menu button was drawn empty in Safari at narrow widths. Fixed in `898fa2a` (explicit icon size); automated regression suite `defm01` (Chromium and WebKit) passed in run #61; Safari re-test by Jada Rivera passed 5 / 5. See [`manual-safari/`](manual-safari/README.md). |
| C-02 | **Accessibility** is checked by automated rules (headings, names, labels, targets, focus indicators, live regions) and design-token contrast; no screen-reader software or per-element contrast audit was used |
| C-03 | **Simulated failures:** network and server failures in the browser tests are produced by Playwright request interception |
| C-04 | **Some setup is done directly in the throwaway database:** unavailable items and staff roles (no website function exists for either) |
| C-05 | **The lifecycle suite** (genuine expiry, restart) runs at desktop size only, because the behaviour under test is server-side |
| C-06 | **Historical prices after a menu price change** are verified at service level only; the website can't change prices (TC-10) |
