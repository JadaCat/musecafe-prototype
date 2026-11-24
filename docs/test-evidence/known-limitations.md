# Known limitations and defects (Milestone 5, Phase T2)

This document keeps three kinds of finding apart:

* **Defects:** behaviour that is wrong compared with the intended design.
* **Known limitations:** deliberate scope or design boundaries, or differences that are documented but not failures
  of a functional test case.
* **Test-coverage limitations.**

No finding in this document was fixed in T2. The application code is unchanged from `79b330b`.

## Defects

### DEF-T2-01 — The + button stays enabled after typing the maximum quantity (99)

| | |
|---|---|
| Found by | `coverage-gaps.e2e.mjs`, TC-06, at all three screen sizes |
| Severity | Low: a user-interface state defect. The 99-unit limit is still enforced: pressing + sends no request and shows an "at most 99" explanation, and the server refuses a 100th unit (400, "A cart line can hold at most 99…") |
| Reproduction | In the cart, type 99 in a line's quantity field and press Enter. After the server confirms ("quantity updated to 99"), the + button for that line is still enabled. Reaching 99 with the + button, or reloading the page, correctly disables it |
| Observed cause | A trace of the cart page showed that, after the page re-rendered from the server's cart (with + disabled), the shared "busy" handler then set the new + button's `disabled` back to `false`. One Enter commits the typed value through both the field's `keydown` handler and its `change` event, so the busy/un-busy bookkeeping in `pages/cart.js` (`act` / `setBusy`) runs out of step with the re-render. `setBusy(false)` treats a freshly rendered control with no saved state as enabled |
| Proposed minimal correction (not applied) | In `setBusy(false)`, only restore controls that `setBusy(true)` disabled (skip elements without the saved marker), and ignore a typed commit while another change is in flight. Front-end only, a few lines; to be approved before any change |
| Affected test case | TC-06, recorded as **Partially passed** |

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
| C-01 | **No manual execution has been recorded.** Six manual scripts are prepared ([`manual-test-checklist.md`](manual-test-checklist.md)) for a human tester |
| C-02 | **Accessibility** is checked by automated rules (headings, names, labels, targets, focus indicators, live regions) and design-token contrast; no screen-reader software or per-element contrast audit was used |
| C-03 | **Simulated failures:** network and server failures in the browser tests are produced by Playwright request interception |
| C-04 | **Some setup is done directly in the throwaway database:** unavailable items and staff roles (no website function exists for either) |
| C-05 | **The lifecycle suite** (genuine expiry, restart) runs at desktop size only, because the behaviour under test is server-side |
| C-06 | **Historical prices after a menu price change** are verified at service level only; the website can't change prices (TC-10) |
