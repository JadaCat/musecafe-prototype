# Muse Café — Functional Testing Report (CEN 4021 Deliverable 5)

| | |
|---|---|
| System | Muse Café: Café and Creative Workspace Management System (customer website and back-end API) |
| Repository and branch | `JadaCat/musecafe-prototype`, branch `phase-3-frontend` |
| Verified commit | `31c36dc` (Milestone 5 T2 approved): application code including the DEF-T2-01 correction (`db7200e`) |
| Test execution | 2026-11-24 (original execution 17:46–17:51 UTC; post-fix verification 18:04–18:09 UTC) |
| Result | **20 of 20 functional test cases passed.** Java 219/219, JavaScript 140/140, browser 845/845. GitHub Actions run #23 passed |

The detailed records are linked from each section:

* the test matrix: [`FUNCTIONAL-TEST-MATRIX.md`](FUNCTIONAL-TEST-MATRIX.md);
* the execution results: [`test-evidence/functional-test-results.md`](test-evidence/functional-test-results.md);
* the evidence index: [`test-evidence/README.md`](test-evidence/README.md).

---

## 1. Testing overview

### System and purpose

Muse Café is a café and creative-workspace prototype. Customers register, sign in, browse the menu, build a cart,
check out with a simulated payment, and review their orders and receipts. The system consists of:

* a Spring Boot 3.3 / Java 21 back end with an H2 database and a JSON API (`/api/**`, bearer-token sessions);
* a website in HTML, CSS and vanilla JavaScript, served by the same application.

### Testing objectives

1. Verify that every core customer function works as specified, end to end, through the website and the API.
2. Verify the critical interactions where errors would cost money or trust: payment outcomes, duplicate submissions,
   interrupted checkouts, session expiry, and data isolation between customers.
3. Verify negative paths: invalid input, unavailable items, quantity limits, unauthorised and staff access, and
   network or server failures.
4. Preserve verifiable evidence (logs, screenshots, environment) and record defects and limitations honestly.

### Scope

**In scope** is the customer journey and its supporting functions:

* registration, sign-in and sign-out, and sessions;
* dashboard, menu and filtering, cart and quantities;
* checkout and eligibility; simulated payment (approved, declined, unknown); confirmation and receipts;
* order history; persistence; authorisation; error handling.

**Out of scope** (not implemented in the prototype's customer website):

* staff and management screens; inventory (FC-05) and loyalty (FC-08) user interfaces;
* real payment processing; performance and load testing.

### Relationship to the Deliverable 5 requirement

Deliverable 5 requires **at least 10 functional test cases** covering core system functions, user journey
touchpoints and critical interactions. This package provides **20** cases (TC-01 to TC-20); §7 maps each one to these
three categories. Every case is backed by automated tests that were executed and recorded. Six cases also have
optional manual scripts for a human tester (§3.6).

## 2. Testing environment

Full details are in [`test-evidence/environment.md`](test-evidence/environment.md).

| Item | Value |
|---|---|
| Operating system | Ubuntu 24.04.5 LTS (Linux 6.18, x86_64), 4 CPUs, 15 GB RAM; a cloud container |
| Java | OpenJDK 21.0.13.1 |
| Maven | 3.9.11 |
| Node.js | v22.23.5 (built-in `node:test`; no npm packages) |
| Browser | Chromium 158.0.8127.36 via Playwright 1.63.0, headless. Desktop 1280×900, tablet 768×1024 and iPhone 13 emulation |
| Application under test | Packaged jar `target/musecafe-prototype-0.1.0-SNAPSHOT.jar`, built from the commit under test |
| Database: Java tests | Private in-memory H2 databases (file databases under `target/` for the restart tests); sample data disabled |
| Database: browser tests | Throwaway H2 file databases under `target/`, recreated for every run. The development sample menu (13 items, 12 orderable) is loaded |
| Development database | `data/musecafedb.mv.db` was never used. Its checksum, size and timestamp were unchanged after every run |
| Payments | Simulated processor: `tok_visa` approved, `tok_decline` declined, `tok_error` no answer. Card numbers are rejected |
| Git | Branch `phase-3-frontend`. Original execution: application code of `79b330b`. Post-fix verification: application code of `db7200e` (= `31c36dc`) |
| Execution dates | 2026-11-24. Original: Maven 17:46:17–17:46:43, Node 17:46:54, browser 17:47:01–17:51:41 UTC. Post-fix: Maven 18:04:15–18:04:40, Node 18:04:40, browser 18:04:45–18:09:35 UTC |

## 3. Testing strategy

### 3.1 Java / JUnit testing (back end)

JUnit 5 with Spring Boot test support: 219 tests in 42 classes (`src/test/java`). The levels are:

* **domain models** (cart and quantity rules, orders);
* **repositories** against real H2 SQL;
* **services:** transactions and rollback, idempotent checkout, payment reconciliation, concurrency (simultaneous
  checkouts, retries and cart updates);
* **HTTP API** through the real request pipeline: envelopes, status codes, authentication and authorisation;
* **end-to-end over HTTP** (`CustomerJourneyEndToEndTest`);
* **persistence across an application restart.**

These tests run in CI on every push.

### 3.2 JavaScript unit testing (website logic)

Node's built-in test runner: 140 tests in 14 files (`src/test/js`). Covered:

* the API client (envelope, 401 handling, network errors);
* form validation; safe redirects;
* menu filtering;
* cart, checkout and order view models;
* idempotency-key handling, checkout recovery and payment retry flows.

The logic lives in DOM-free modules, so it is tested without a browser. These tests run in CI.

### 3.3 Browser integration testing

Playwright drives real Chromium against the packaged application on a throwaway database, at desktop, tablet and
mobile sizes. There are nine suites with 845 checks (`src/test/browser`, run by `tools/run-browser-tests.sh`):

| Suite | Checks | Purpose |
|---|---|---|
| `journey` | 63 | The complete 16-step customer journey (§3.4) |
| `site-audit` | 129 | Navigation and authentication state, accessibility rules on every page, security, failures never shown as success |
| `auth-dashboard` | 100 | Registration, sign-in and sign-out, sessions, dashboard |
| `menu` | 131 | Menu, filters, add to cart |
| `cart` | 138 | Quantities, removal, clearing, unavailable lines, checkout eligibility |
| `checkout` | 123 | Payment outcomes, retry, idempotent recovery, confirmation |
| `orders` | 87 | Order history |
| `coverage-gaps` | 60 | Unavailable items on the real menu, the 99-unit limit (and DEF-T2-01 regressions), the dashboard's five-order limit, an API validation observation |
| `lifecycle` | 14 | Genuine session expiry (20-second sessions) and persistence across an application restart (desktop size) |

The browser tests use the real API. Playwright request interception is used only to simulate states the live system
can't produce on demand, such as network and server failures. Some situations are set up directly in the throwaway
database because the website has no function for them: unavailable items and staff roles. The browser suites run
locally, not in CI (L-02, §8.2).

### 3.4 Complete customer journey testing

`journey.e2e.mjs` runs the whole customer journey through the user interface at each size:

1. open the site;
2. register;
3. sign in;
4. dashboard;
5. filter the menu;
6. add three items;
7. change quantities;
8. review the total;
9. checkout;
10. approved payment;
11. confirmation and receipt;
12. order history;
13. reopen the order;
14. dashboard;
15. sign out;
16. sign in again.

It requires the order number, items, quantities, prices, totals, statuses and receipt to be identical on every page
and equal to the API. `CustomerJourneyEndToEndTest` covers the same journey at API level.

### 3.5 Positive and negative scenarios

| Positive (valid use) | Negative (invalid use, failures, abuse) |
|---|---|
| Register, sign in, sign out | Empty or malformed forms, short or mismatched passwords, duplicate e-mail, wrong password |
| Browse and filter; add to cart; change quantities; remove; clear | Typed 100, -1 or "abc"; 100th unit; unavailable items (on the menu, in the cart, at checkout); empty cart |
| Approved payment; confirmation; history; dashboard | Declined payment; unknown outcome; duplicate clicks; lost responses; refresh mid-checkout |
| Session continuity; persistence across sign-out and restart | Expired session; old session after restart; open-redirect attempts; another customer's order; staff accounts; network and server failures; malformed links |

### 3.6 Automated and manual verification

**All 20 test cases are verified by automated tests that were executed and recorded** (Java, Node and browser).
Six cases also have manual scripts in [`test-evidence/manual-test-checklist.md`](test-evidence/manual-test-checklist.md):

* M-01 registration and login;
* M-02 session expiration;
* M-03 successful checkout;
* M-04 declined payment and retry;
* M-05 unknown payment outcome;
* M-06 complete journey.

They are optional supplementary verification for a human tester, and their status is **Not Executed**: no manual test
results are claimed in this report. *(Update, Milestone 6, 2026-12-09: the six scripts were executed by automated browser execution in GitHub Actions run #52, 6 of 6 passed; see [`test-evidence/supplementary/`](test-evidence/supplementary/README.md). They remain supplementary to TC-01–TC-20, and no test has been executed manually.)* *(Update, 8 Dec 2026: Jada Rivera executed parts of M-01 and M-03–M-06 manually in Safari on macOS; M-02 was not executed manually. One defect, DEF-M-01, was found. See [`test-evidence/manual-safari/`](test-evidence/manual-safari/README.md).)*

## 4. Functional test cases

> **Audit note (Milestone 6 D5, 2026-12-08).** The per-suite browser logs named in the evidence rows below
> (`logs/browser-<suite>.log`, `logs/post-fix/browser-<suite>.log` and
> `logs/post-fix/browser-coverage-gaps-against-unfixed-code.log`) were produced in the 2026-11-24 executions but were
> **never committed**: the repository's `*.log` ignore rule excluded them, and the original files no longer exist.
> The committed record of those executions is the runner summaries (`logs/browser-runner-summary.txt`, with the
> original `coverage-gaps 42/45` failure, and `logs/post-fix/browser-runner-summary.txt`), the Java and JavaScript
> summaries, the per-case results in `functional-test-results.md` and the 27 screenshots. The recorded results are
> unchanged. Later full browser logs of the same suites (not the original executions) are kept as the
> `browser-test-results` artifact of the manual GitHub Actions runs (#29, #33, #38, #40 and the final run on `main`).


The full procedures and traceability for each case are in [`FUNCTIONAL-TEST-MATRIX.md`](FUNCTIONAL-TEST-MATRIX.md).
The complete recorded results, including actual values and every cited check, are in
[`test-evidence/functional-test-results.md`](test-evidence/functional-test-results.md).

Each case below summarises the essentials. Evidence names a log in `test-evidence/logs/post-fix/` (final run) or
`test-evidence/logs/` (original run), and screenshots in `test-evidence/screenshots/`. "J/N/B" marks the Java, Node and
browser levels that cover the case.

### TC-01 — Customer registration (J/N/B)

| | |
|---|---|
| Objective | A visitor creates an account; invalid or duplicate data is refused clearly; the new customer is signed in |
| Preconditions | Application running; e-mail not registered |
| Procedure | Submit an empty form, then a malformed e-mail, a short password and a mismatched confirmation; register validly; register the same e-mail again in upper case |
| Expected | Field errors with nothing sent; account created and signed in; duplicate refused on the e-mail field |
| Actual | As expected. Errors read "Enter an e-mail address like name@example.com." / "Use at least 8 characters." / "Passwords don't match."; registration opened the dashboard; the duplicate was reported on the e-mail field. Observation: the API alone accepts a 1-character password and a malformed e-mail (L-01, §8.2) |
| Status | **Pass** |
| Evidence | `browser-auth-dashboard.log`, `browser-journey.log` (step 2), `browser-coverage-gaps.log` (TC-01 observation); `AuthApiTest`, `AccountServicePersistenceTest`; `TC-01-registration-validation-errors-desktop.png` |

### TC-02 — Customer login and logout (J/N/B)

| | |
|---|---|
| Objective | Valid credentials sign in; wrong ones are refused generically; sign-out ends the session on the server and in the browser |
| Preconditions | Registered customer |
| Procedure | Wrong password; correct sign-in; sign out; reuse the old token; open the dashboard |
| Expected | Generic error with the password cleared; dashboard; "Signed out" with storage cleared; 401; redirect to login |
| Actual | As expected; the old token got 401 from `/api/me`; a double submit sent one login request |
| Status | **Pass** |
| Evidence | `browser-auth-dashboard.log`, `browser-journey.log` (steps 3, 15); `AuthApiTest`, `AccountCredentialVerifierTest`; `TC-02-login-failed-wrong-password-mobile.png` |

### TC-03 — Authentication and expired sessions (J/N/B)

| | |
|---|---|
| Objective | Unauthenticated and expired access is refused safely; the customer returns to the requested page after signing in |
| Preconditions | Customer account; for genuine expiry, the application started with `musecafe.session.duration=PT20S` |
| Procedure | Open protected pages while signed out. Sign in, then leave the session idle past its lifetime (no logout, token untouched), then use it. Try open-redirect values |
| Expected | Redirect to login with `next`; the expired token refused; "Your session has ended"; return after signing in; unsafe `next` values stay on the site |
| Actual | As expected. After 23 s the unaltered token got **401**, `/orders.html` led to `/login.html?next=%2Forders.html&expired=1` with the notice, and sign-in returned to the page. All protected pages redirected; four open-redirect values landed on the dashboard |
| Status | **Pass** |
| Evidence | `browser-lifecycle.log` (TC-03), `browser-site-audit.log`, `browser-auth-dashboard.log`; `CustomerJourneyEndToEndTest`; `TC-03-genuine-session-expiry-login-notice-desktop.png` |

### TC-04 — Menu browsing and filtering (J/N/B)

| | |
|---|---|
| Objective | Anyone can browse the menu by category and filter it with mouse or keyboard |
| Preconditions | Sample menu loaded |
| Procedure | Open the menu signed out; choose a category; use the keyboard; open a deep link and an unknown category; choose *All items* |
| Expected | All orderable items in API category order; filtering without a reload, with the URL updated and the change announced; keyboard works; empty-category state |
| Actual | 12 items in 4 categories (Coffee / Tea & Other Drinks / Bakery / Light Bites). Bakery filtered to 3 items with "Showing 3 items in Bakery." announced and `?category=bakery`. Keyboard and deep links worked |
| Status | **Pass** |
| Evidence | `browser-menu.log` (131/131), `browser-journey.log` (step 5); `MenuApiTest`; `TC-04-menu-filtered-by-category-desktop.png`, `TC-04-menu-mobile.png` |

### TC-05 — Adding products to the cart (J/N/B)

| | |
|---|---|
| Objective | Signed-in customers add items; signed-out visitors are redirected and returned; rapid clicks add once |
| Preconditions | Customer account; menu available |
| Procedure | *Add to cart* while signed out; sign in; add; click repeatedly during a slow response |
| Expected | Login with a return destination and nothing sent; back at the item; a notice with *View cart*; one request |
| Actual | As expected; `GET /api/cart` confirmed quantity 1; repeated clicks sent one request |
| Status | **Pass** |
| Evidence | `browser-menu.log`, `browser-journey.log` (step 6); `CartApiTest`, `CartConcurrencyTest`; `TC-05-added-to-cart-notification-desktop.png` |

### TC-06 — Updating item quantities (J/N/B)

| | |
|---|---|
| Objective | Quantities change through +, − or typing; invalid values are refused; the server is authoritative; the 99-unit maximum is respected |
| Preconditions | Cart with items |
| Procedure | +, −, typed values, invalid input, Escape, rapid clicks, a failed update; type 99, then 100; add one more from the menu; regression checks for DEF-T2-01 (§6) |
| Expected | Server-confirmed updates; invalid input never sent; one request at a time; + disabled at 99; no 100th unit |
| Actual | **Original execution:** everything held except "+ is disabled at 99 after typing 99" (3 FAILs, defect DEF-T2-01; the limit itself was still enforced). **After the fix:** all checks passed, including the eight regression checks (§6) |
| Status | **Pass** (original execution: Partially passed; see §6) |
| Evidence | `logs/browser-coverage-gaps.log` (original, 3 FAILs); `logs/post-fix/browser-coverage-gaps.log` (60/60); `logs/post-fix/browser-coverage-gaps-against-unfixed-code.log`; `browser-cart.log`; `CartTest`, `CartServicePersistenceTest`; `TC-06-DEF-T2-01-before-fix-desktop.png`, `TC-06-cart-at-99-after-fix-desktop.png` |

### TC-07 — Removing items and clearing the cart (J/N/B)

| | |
|---|---|
| Objective | Remove single items or clear the cart, with confirmation; the page changes only after the server confirms |
| Preconditions | Cart with several items |
| Procedure | *Remove* a line; type 0; *Clear cart* and cancel (Escape, *Keep my cart*); confirm |
| Expected | Line removed on the server; empty state; cancelling sends nothing; `DELETE /api/cart` and an announcement |
| Actual | As expected; the dialog read "removes all 3 items"; focus was kept after removal |
| Status | **Pass** |
| Evidence | `browser-cart.log`; `CartTest`, `CartServicePersistenceTest`; `TC-07-clear-cart-confirmation-tablet.png` |

### TC-08 — Checkout eligibility and validation (J/N/B)

| | |
|---|---|
| Objective | Checkout only for a non-empty cart of available items, with the reason explained otherwise; the server's final check is respected |
| Preconditions | Empty cart / cart with an unavailable item / valid cart |
| Procedure | Open checkout with an empty and with a blocked cart; make an item unavailable while the page is open, then place the order; send an invalid key or a card number to the API |
| Expected | Disabled with a reason; refused (409) with no order; 400 with nothing written |
| Actual | As expected; the server's 409 was explained and no order was created; Java confirmed 400s for invalid keys and card numbers |
| Status | **Pass** |
| Evidence | `browser-checkout.log`, `browser-cart.log`; `OrderServicePersistenceTest`, `OrderApiTest`, `PaymentIntegrationTest`; `TC-08-checkout-blocked-unavailable-item-desktop.png`, `TC-08-cart-empty-checkout-disabled-desktop-post-fix-run.png`, `TC-08-cart-empty-state-mobile.png` |

### TC-09 — Successful payment (J/N/B)

| | |
|---|---|
| Objective | An approved demonstration payment places and pays the order exactly once |
| Preconditions | Customer with a valid cart |
| Procedure | Check the payment options; choose Approved; place the order; click repeatedly during a slow response |
| Expected | Three labelled simulated options and no card field; one request with an `Idempotency-Key`; PAID/COMPLETED; cart emptied |
| Actual | As expected; body `{"cardToken":"tok_visa"}` with key `checkout-<uuid>`; one order for repeated clicks |
| Status | **Pass** |
| Evidence | `browser-checkout.log`, `browser-journey.log` (step 10); `StubCardPaymentProcessorTest`; `TC-09-checkout-demo-payment-desktop.png` |

### TC-10 — Order confirmation and receipt (J/N/B)

| | |
|---|---|
| Objective | The confirmation shows number, status, items at historical prices, quantities, total and receipt |
| Preconditions | A paid order |
| Procedure | Read the confirmation; reopen the order directly; check historical prices after a price change |
| Expected | Every value equals the server's order; prices are kept; no payment form |
| Actual | As expected (e.g. `MC-ORD-20261124-44A699C7`, receipt `MC-20261124-7AE99FBC`, $20.75). Historical prices after a price change are verified at service level (the website can't change prices) |
| Status | **Pass** |
| Evidence | `browser-checkout.log`, `browser-journey.log` (steps 11, 13); `OrderServicePersistenceTest`, `OrderTest`; `TC-10-order-confirmation-receipt-mobile.png` |

### TC-11 — Declined payment and retry (J/N/B)

| | |
|---|---|
| Objective | A decline keeps the order and allows an explicit retry on the same order, never a new order |
| Preconditions | Customer with a valid cart |
| Procedure | Pay with Declined; read the order; retry with Approved; lose the answer to a retry |
| Expected | HTTP 200 with AWAITING_PAYMENT/FAILED; retry form; one payment request; PAID; no new order; reconciled after a lost answer |
| Actual | As expected; the order count rose by one in total; a lost retry answer led to a reload that showed the order paid |
| Status | **Pass** |
| Evidence | `browser-checkout.log`, `browser-site-audit.log`; `OrderConcurrencyTest`; `TC-11-declined-payment-retry-desktop.png` |

### TC-12 — Unknown payment outcome (J/N/B)

| | |
|---|---|
| Objective | An unknown outcome is shown as pending; no automatic retry and no retry offered |
| Preconditions | Customer with a valid cart |
| Procedure | Pay with Unknown outcome; read the order; *Check status again*; attempt a retry through the API |
| Expected | PAYMENT_PENDING with an explanation; no retry form; the status check only reads; API retry refused (409) |
| Actual | As expected; no POST was sent by the status check |
| Status | **Pass** |
| Evidence | `browser-checkout.log`, `browser-orders.log`; `CustomerJourneyEndToEndTest`; `TC-12-unknown-outcome-pending-tablet.png` |

### TC-13 — Interrupted checkout and idempotent recovery (J/N/B)

| | |
|---|---|
| Objective | A lost response, a refresh or an expired session never produces a duplicate order or payment |
| Preconditions | Customer with a valid cart |
| Procedure | Lose the answer after the server placed the order, then finish; refresh mid-request; let the session expire at *Place order* |
| Expected | Recovery offered; the same `Idempotency-Key` returns the same order; exactly one order in each case |
| Actual | As expected in all three cases |
| Status | **Pass** |
| Evidence | `browser-checkout.log`; `OrderServicePersistenceTest`, `OrderConcurrencyTest`; Node `checkout-attempt`, `checkout`; `TC-13-interrupted-checkout-recovery-mobile.png` |

### TC-14 — Order history and dashboard consistency (J/N/B)

| | |
|---|---|
| Objective | History and dashboard show the same orders, totals, statuses and receipts; the dashboard shows the five most recent |
| Preconditions | Customer with orders |
| Procedure | Open the history and dashboard and compare them with the orders; create seven orders |
| Expected | Newest first; statuses distinguished; receipts only when issued; identical values; at most five on the dashboard |
| Actual | As expected; with 7 orders the dashboard showed exactly the 5 newest, and the history showed all 7 |
| Status | **Pass** |
| Evidence | `browser-orders.log`, `browser-coverage-gaps.log` (TC-14), `browser-journey.log` (steps 12–14); `DashboardServiceTest`, `DashboardApiTest`; `TC-14-order-history-statuses-desktop.png`, `TC-14-dashboard-five-of-seven-desktop.png` |

### TC-15 — Customer data isolation (J/B)

| | |
|---|---|
| Objective | A customer can never see or pay another customer's orders, cart or dashboard data |
| Preconditions | Customers A (with orders) and B |
| Procedure | As B: open A's order URL; call the order and payment endpoints; open the history |
| Expected | "Order not found" with nothing shown; 404s; empty history |
| Actual | As expected: `{"get":404,"pay":404,"list":0}` |
| Status | **Pass** |
| Evidence | `browser-site-audit.log`, `browser-checkout.log`; `CustomerJourneyEndToEndTest`, `OrderApiTest`, `DashboardApiTest`, `CartApiTest` (log evidence; no screenshot) |

### TC-16 — Staff authorization restrictions (J/N/B)

| | |
|---|---|
| Objective | Staff accounts can browse the menu but use no customer operation, with an explanation |
| Preconditions | A staff (BARISTA) account. Browser tests change a role in the throwaway database (there is no staff management in the website) |
| Procedure | Sign in as staff; open each customer page; add to cart; call each customer endpoint |
| Expected | An explanation without a retry on every page; "Only customer accounts…"; 403 everywhere |
| Actual | As expected: six endpoints returned `403,403,403,403,403,403` |
| Status | **Pass** |
| Evidence | `browser-site-audit.log`; `CustomerJourneyEndToEndTest`, `DashboardServiceTest` (log evidence; no screenshot) |

### TC-17 — Persistence across sessions (J/B)

| | |
|---|---|
| Objective | Data survives sign-out and sign-in and an application restart; old sessions are refused after a restart |
| Preconditions | File-based throwaway database |
| Procedure | Create an account, a paid order and a cart; sign out and in; stop and restart the application on the same database; reuse the old token; sign in |
| Expected | Data unchanged; the old token refused |
| Actual | As expected: order `MC-ORD-20261124-C1C2768D` (receipt `MC-20261124-876275CC`) and the cart were unchanged after the restart; the old token got 401 |
| Status | **Pass** |
| Evidence | `browser-lifecycle.log` (TC-17), `browser-journey.log` (steps 15–16); `PersistenceAcrossRestartTest`, `CartPersistenceAcrossRestartTest`, `OrderPersistenceAcrossRestartTest`, `JourneyAcrossRestartEndToEndTest`; `TC-17-order-history-after-restart-desktop.png` |

### TC-18 — Invalid inputs and error handling (J/N/B)

| | |
|---|---|
| Objective | Invalid input is refused clearly; failures show recovery options and are never reported as success |
| Preconditions | Application running |
| Procedure | Malformed and invalid API requests; invalid form input; a malformed order link; simulated network and server failures on each page |
| Expected | JSON error envelopes; "Order not found"; error states with a working *Try again*; no false success |
| Actual | As expected. Website failures were simulated by request interception |
| Status | **Pass** |
| Evidence | `browser-site-audit.log`, `browser-menu.log`, `browser-cart.log`, `browser-orders.log`, `browser-auth-dashboard.log`; `ApiRequestMapperTest`, `ApiGatewayIntegrationTest`, `AuthApiTest`; `TC-18-menu-server-error-retry-desktop-post-fix-run.png`, `TC-18-menu-server-error-mobile.png` |

### TC-19 — Unavailable menu items (J/N/B)

| | |
|---|---|
| Objective | Unavailable items can't be ordered; items that become unavailable are flagged and block checkout |
| Preconditions | An item made unavailable in the throwaway database (real back end) |
| Procedure | Make an item unavailable and open the menu; add it through the API; make an item unavailable after the menu loaded and click *Add to cart*; check the cart and checkout with an unavailable line |
| Expected | Not offered; refused (409); the card turns unavailable with nothing added; the cart flags the line, excludes it from the subtotal and blocks checkout |
| Actual | As expected: 11 of 12 items offered; 409 on add; the card turned "Unavailable"; the cart and checkout behaved as expected with the server's 409 |
| Status | **Pass** |
| Evidence | `browser-coverage-gaps.log` (TC-19), `browser-cart.log`, `browser-checkout.log`; `CartApiTest`, `CartServicePersistenceTest`, `MenuApiTest`; `TC-19-menu-item-became-unavailable-desktop.png`, `TC-19-cart-unavailable-line-mobile.png` |

### TC-20 — Complete end-to-end customer journey (J/B)

| | |
|---|---|
| Objective | The website and back end work together from the landing page to sign-out, with consistent data |
| Preconditions | Packaged application, fresh throwaway database |
| Procedure | The 16 steps in §3.4 at desktop, tablet and mobile |
| Expected | Every step succeeds; identical order data on every page and in the API; no overflow, token leaks or JavaScript errors |
| Actual | As expected at all three sizes (e.g. $20.75 = $7.50 + $9.00 + $4.25; the same order number and receipt everywhere) |
| Status | **Pass** (automated; the optional manual walkthrough M-06 has not been executed) |
| Evidence | `browser-journey.log` (63/63); `CustomerJourneyEndToEndTest.completeCustomerJourneyOverHttp`; `TC-20-journey-cart-desktop.png`, `TC-20-journey-confirmation-desktop.png`, `TC-20-journey-dashboard-mobile.png` |

## 5. Test execution results

Per-suite detail and log links are in
[`test-evidence/automated-test-results.md`](test-evidence/automated-test-results.md). All runs were on 2026-11-24 in the
environment of §2, against throwaway databases.

### Final results (post-fix verification, 18:04–18:09 UTC)

| Suite | Tests / checks | Passed | Failed | Skipped |
|---|---|---|---|---|
| Java (`mvn -B clean test`) | 219 (42 classes) | **219** | 0 | 0 |
| JavaScript (`node --test`) | 140 (14 files) | **140** | 0 | 0 |
| Browser (`tools/run-browser-tests.sh`, 9 suites) | 845 | **845** | 0 | 0 |
| **Functional test cases** | 20 | **20** | 0 | — |

Browser by suite: journey 63, site audit 129, auth-dashboard 100, menu 131, cart 138, checkout 123, orders 87,
coverage gaps 60, lifecycle 14.

### Original execution (17:46–17:51 UTC, kept as recorded)

| Suite | Result |
|---|---|
| Java | 219/219 |
| JavaScript | 140/140 |
| Browser | 827/830: 3 failed (DEF-T2-01, the same check at three sizes) |
| Functional test cases | 19 Pass, 1 Partially passed (TC-06) |

**Continuous integration:** GitHub Actions runs the Java and Node suites on every push. Run #23 on `31c36dc` passed:
Java 219, 0 failures; Node 140 passed; development database untouched.

## 6. Defect identification and resolution — DEF-T2-01

The full record is in [`test-evidence/known-limitations.md`](test-evidence/known-limitations.md).

| Stage | Record |
|---|---|
| **Initial failure** | Original execution, TC-06, `coverage-gaps.e2e.mjs` at all three sizes. After typing 99 in a cart quantity field and pressing Enter, the server accepted 99, but the **+ button stayed enabled**. The limit itself held: pressing + sent no request, and the server refuses a 100th unit. Severity: low (user-interface state). Evidence: `logs/browser-coverage-gaps.log` (3 FAIL lines), `TC-06-DEF-T2-01-before-fix-desktop.png` |
| **Confirmed root cause** | Not a duplicate request: one PUT was sent. An instrumented trace showed the sequence. After the server answered, the page cleared its busy state and re-rendered the cart. Removing the focused, edited quantity field during that re-render made the browser fire the field's `change` event synchronously, mid-render, while the field was still attached. That started a second, overlapping update cycle, which found nothing to send. Its un-busy step (`setBusy(false)`) then ran over the newly rendered controls and, finding no saved state, enabled them, including + at 99. The same overlap could re-enable + on an unavailable line |
| **Corrective action** | `src/main/resources/static/js/pages/cart.js` only (commit `db7200e`; front end; the back end's 1–99 rule is unchanged). (a) A page-level guard spans a whole change, including its re-render, so a typed commit or click arriving meanwhile is ignored. (b) `setBusy(false)` restores only controls that `setBusy(true)` disabled |
| **Regression testing** | TC-06 in `coverage-gaps.e2e.mjs` (commit `3a64597`), at three sizes: typing 99 and Enter disables + (one request); + at 99 sends nothing; − re-enables +; repeated Enter sends one update; rapid typed and clicked changes leave every control matching the server; keyboard + and −; + stays disabled on an unavailable line after a typed change; limits outside the cart unchanged. **Validity:** against the original code these checks failed 7 times (53/60; `logs/post-fix/browser-coverage-gaps-against-unfixed-code.log`) |
| **Final verification** | Post-fix run: coverage gaps 60/60, all browser suites 845/845, Java 219/219, Node 140/140 (`logs/post-fix/`); `TC-06-cart-at-99-after-fix-desktop.png` shows + disabled at 99. TC-06 moved from Partially passed to **Pass**. GitHub Actions run #23 passed |

No other defects were found during Milestone 5 testing.

## 7. Requirements traceability

### 7.1 Functional components and features

The component IDs below are those of the Deliverable 4 component design: functional components FC-01 User &
Account Management, FC-02 Menu Management, FC-03 Order Management and FC-04 Payment Management, and middleware
components MW-02 to MW-06. **Correction (Milestone 6 D3):** the first version of this table marked the cart, checkout,
order and dashboard functions "—" because Deliverable 4 was not in the repository. Deliverable 4 defines FC-03 Order
Management as covering the cart, quantity changes, item removal, total calculation and order submission, so they are
now traced to FC-03. Only the component column changed; the recorded results are unchanged.

| Test case | Functional component | Implemented feature (API / page) |
|---|---|---|
| TC-01 | FC-01 | Registration: `POST /api/accounts`; `login.html` |
| TC-02 | FC-01 | Sign-in and sign-out: `POST /api/auth/login`, `/logout`, `GET /api/me` |
| TC-03 | FC-01 (sessions) | Authentication and session expiry: all protected pages and endpoints |
| TC-04 | FC-02 | Menu: `GET /api/menu`; `menu.html` filters |
| TC-05 | FC-03 | Add to cart: `POST /api/cart/items`; menu |
| TC-06 | FC-03 | Quantities: `PUT /api/cart/items/{id}`; `cart.html` |
| TC-07 | FC-03 | Remove and clear: `DELETE /api/cart/items/{id}`, `DELETE /api/cart` |
| TC-08 | FC-03 | Checkout eligibility: `POST /api/checkout`; cart and checkout pages |
| TC-09 | FC-04; FC-03 (checkout) | Simulated card payment; checkout |
| TC-10 | FC-03 (order); FC-04 (receipt) | Confirmation: `GET /api/orders/{id}`; `order.html` |
| TC-11 | FC-04 | Declined payment and retry: `POST /api/orders/{id}/payment` |
| TC-12 | FC-04 | Unknown payment outcome (pending) |
| TC-13 | FC-03, FC-04; MW-06 | Idempotent checkout and recovery (`Idempotency-Key`) |
| TC-14 | FC-03; FC-01 + FC-03 (dashboard) | Order history `GET /api/orders`; dashboard `GET /api/dashboard` |
| TC-15 | MW-04 with FC-01 (identity); FC-03 data | Data isolation: customer from the session only |
| TC-16 | MW-04 with FC-01 (roles) | Staff authorisation (403) on customer operations |
| TC-17 | MW-05, MW-06; FC-01, FC-03 data | Persistence (H2) across sign-out and restart |
| TC-18 | MW-02 (all API endpoints) | Error envelopes, validation, failure handling |
| TC-19 | FC-02, FC-03 | Item availability |
| TC-20 | FC-01, FC-02, FC-03, FC-04 | The complete customer journey |

FC-05 Inventory Management and FC-08 Loyalty Management exist as back-end modules but are not part of the customer
website. FC-06 Workspace Reservation, FC-07 Event Management, FC-09 Employee Management and FC-10 Reporting &
Analytics are not implemented in the prototype. None of these are covered by these functional test cases.

### 7.2 User journey touchpoints

| Touchpoint | Test cases |
|---|---|
| Landing and registration | TC-01, TC-20 |
| Sign-in and sign-out | TC-02, TC-03, TC-17, TC-20 |
| Dashboard | TC-14, TC-16, TC-20 |
| Menu | TC-04, TC-05, TC-19, TC-20 |
| Cart | TC-05, TC-06, TC-07, TC-08, TC-19, TC-20 |
| Checkout and payment | TC-08, TC-09, TC-11, TC-12, TC-13, TC-20 |
| Order confirmation | TC-10, TC-11, TC-12, TC-20 |
| Order history | TC-14, TC-15, TC-17, TC-20 |

### 7.3 Deliverable 5 requirement: at least 10 functional test cases

| Category required | Test cases | Count |
|---|---|---|
| Core system functions | TC-01, 02, 04, 05, 06, 07, 09, 10, 14, 17 | 10 |
| User journey touchpoints | TC-20 (whole journey), plus every touchpoint in §7.2 | 1 end-to-end + 8 touchpoints |
| Critical interactions | TC-03, 08, 11, 12, 13, 15, 16, 18, 19 | 9 |
| **Total distinct test cases** | TC-01 to TC-20 | **20 (minimum 10)** |

All 20 have expected results, executed results, a status and evidence. The requirement is met with a margin.

## 8. Known limitations

Full details are in [`test-evidence/known-limitations.md`](test-evidence/known-limitations.md).

### 8.1 Functional defects

* **DEF-T2-01** (+ enabled after typing 99): **resolved** and verified (§6).
* No open functional defects.

### 8.2 Accepted prototype limitations (not failures)

| ID | Limitation |
|---|---|
| L-01 | **Back-end and front-end validation differ:** the API accepts any non-blank password and an e-mail without format checks; the website enforces the format and 8–128 characters |
| L-02 | **Browser coverage:** Chromium only (three emulated sizes); Firefox, Safari and real devices not tested. The browser suites run locally (`tools/run-browser-tests.sh`), not in GitHub Actions, which runs the Java and Node suites |
| L-03 | **In-memory sessions:** 30 minutes, lost on restart, no refresh; customers sign in again |
| L-04 | **Pending payments** (`tok_error`) can only be resolved by a staff service operation with no web endpoint |
| L-05 | **Checkout recovery is per browser tab** (`sessionStorage`) |
| L-06 | **The menu hides unavailable items** rather than listing them as unavailable |
| L-07 | **No staff interface** |
| L-08 | **Simulated payments only** |
| L-09 | **No paging or filtering of order history** |
| L-10 | **Times are server-local, without a time zone** |

### 8.3 Testing coverage limitations

| ID | Limitation |
|---|---|
| C-01 | **Manual scripts not executed:** M-01 to M-06 are available but have no recorded results (2026-12-09: executed automatically in run #52, 6/6 passed; see `test-evidence/supplementary/`) |
| C-02 | **Accessibility** is verified by automated rules and design-token contrast, not with screen-reader software |
| C-03 | **Simulated failures:** network and server failures in browser tests use request interception |
| C-04 | **Some set-up is done in the throwaway database:** unavailable items and staff roles |
| C-05 | **The lifecycle suite** (genuine expiry and restart) runs at desktop size only |
| C-06 | **Historical prices after a price change** are verified at service level only |

## 9. Testing conclusion

The functional testing of Muse Café verified the following through executed, recorded automated tests at the back-end,
unit and browser levels:

* the complete customer journey works end to end;
* data (order numbers, items, quantities, money, statuses and receipts) is consistent across every page and the API;
* the critical interactions behave safely:
  * payments are never duplicated, including after lost responses, refreshes and expired sessions;
  * unknown payment outcomes are never retried automatically;
  * customers can't reach each other's data;
  * staff accounts are kept out of customer operations;
  * invalid input and failures are handled without false success.

One user-interface defect (DEF-T2-01) was found, root-caused, corrected and verified with regression tests that
demonstrably detect it.

**Final status:** 20 of 20 functional test cases passed. Java 219/219, JavaScript 140/140, browser 845/845, and GitHub
Actions run #23 passed on `31c36dc`. The development database was never modified. The remaining items are documented
prototype or coverage limitations, not failed requirements. The optional manual scripts have **not** been executed,
and no manual results are claimed. On this evidence the functional testing package is ready for submission as part
of Deliverable 5.
