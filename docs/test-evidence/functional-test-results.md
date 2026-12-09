# Functional test results (Milestone 5, Phase T2)

The test cases are defined in [`../FUNCTIONAL-TEST-MATRIX.md`](../FUNCTIONAL-TEST-MATRIX.md) (full procedures and
traceability). The results come from the automated runs of 2026-11-24 described in
[`environment.md`](environment.md) and [`automated-test-results.md`](automated-test-results.md).

**Two executions are recorded.**

1. **Original execution** (17:46–17:51 UTC, application at `79b330b`). Logs are in [`logs/`](logs/). It found defect
   DEF-T2-01 (TC-06: 19 Pass, 1 Partially passed).
2. **Post-fix verification** (18:04–18:09 UTC, after the approved DEF-T2-01 correction in `pages/cart.js`). Logs are
   in [`logs/post-fix/`](logs/post-fix/). Every suite was rerun in full.

The sections below give the original result. TC-06 also records the post-fix verification and its final status.
No other case changed between the two executions: every check that passed in the original run passed again.

## How to read this record

**Status**

* **Pass:** the cited evidence shows every expected behaviour.
* **Partially passed:** part of the expected behaviour was not shown, or a defect was found; the uncovered or failing
  part is named.
* **Fail:** the core behaviour does not work.

**Execution**

* **Automated-J:** JUnit/Maven.
* **Automated-N:** Node unit tests.
* **Automated-B:** Playwright in Chromium against the packaged jar on a throwaway database.

No manual execution has been carried out. Six cases have manual scripts ready
([`manual-test-checklist.md`](manual-test-checklist.md)) for a human tester. *(Update, 8 Dec 2026: Jada Rivera executed parts of M-01 and M-03–M-06 manually in Safari on macOS; M-02 was not executed manually. One defect, DEF-M-01, was found. See [`manual-safari/`](manual-safari/README.md).)*

**Evidence**

* Java: [`logs/java-maven-summary.txt`](logs/java-maven-summary.txt) (per-class counts; every test in every class
  passed).
* Node: [`logs/javascript-node-tests.txt`](logs/javascript-node-tests.txt).
* Browser: `logs/browser-<suite>.log`, where each check is listed by name with PASS or FAIL. Browser suites ran at
  three sizes (desktop, tablet, mobile) unless stated otherwise.
* Screenshots: [`screenshots/`](screenshots/).

## Summary

| ID | Feature | Status | Execution |
|---|---|---|---|
| TC-01 | Customer registration | Pass (with a recorded observation) | J, N, B |
| TC-02 | Login and logout | Pass | J, N, B |
| TC-03 | Authentication and expired sessions | Pass | J, N, B (genuine expiry added in T2) |
| TC-04 | Menu browsing and filtering | Pass | J, N, B |
| TC-05 | Adding products to the cart | Pass | J, N, B |
| TC-06 | Updating item quantities | **Pass after fix** (original execution: Partially passed, DEF-T2-01) | J, N, B |
| TC-07 | Removing items and clearing the cart | Pass | J, N, B |
| TC-08 | Checkout eligibility and validation | Pass | J, N, B |
| TC-09 | Successful payment | Pass | J, N, B |
| TC-10 | Order confirmation and receipt | Pass | J, N, B |
| TC-11 | Declined payment and retry | Pass | J, N, B |
| TC-12 | Unknown payment outcome | Pass | J, N, B |
| TC-13 | Interrupted checkout and idempotent recovery | Pass | J, N, B |
| TC-14 | Order history and dashboard consistency | Pass | J, N, B (five-order limit added in T2) |
| TC-15 | Customer data isolation | Pass | J, B |
| TC-16 | Staff authorization restrictions | Pass | J, N, B |
| TC-17 | Persistence across sessions | Pass | J, B (browser restart added in T2) |
| TC-18 | Invalid inputs and error handling | Pass (website failures simulated) | J, N, B |
| TC-19 | Unavailable menu items | Pass | J, N, B (real-backend menu path added in T2) |
| TC-20 | Complete end-to-end customer journey | Pass (automated); manual walkthrough pending | J, B |

**Final totals (after the post-fix verification): 20 Pass, 0 Partially passed, 0 Fail.**
Original execution: 19 Pass, 1 Partially passed (TC-06), 0 Fail.

---

## TC-01 — Customer registration

* **Objective:** a visitor creates an account; invalid or duplicate data is refused with a clear message; the new
  customer is signed in.
* **Preconditions:** application running; e-mail not yet registered.
* **Procedure:** submit an empty form, then a malformed e-mail, a short password and a mismatched confirmation;
  register validly; register the same e-mail again in a different case (matrix TC-01).
* **Expected:** field errors and nothing sent; the account is created and signed in; the duplicate is refused on the
  e-mail field.
* **Actual result:**
  * The website reported the e-mail format, the 8-character minimum and the mismatch ("Enter an e-mail address like
    name@example.com." / "Use at least 8 characters." / "Passwords don't match.").
  * Valid registration signed in and opened the dashboard.
  * The duplicate (upper-case e-mail) was reported on the e-mail field.
  * Java confirmed the hashed password and profile, duplicate rejection and rollback.
  * **Observation:** the API itself accepted a 1-character password and a malformed e-mail (201); only blank values
    were refused (400). Recorded output: `{"shortPassword":201,"badEmail":201,"blankPassword":400}`.
* **Status:** **Pass**. The website meets the expectation. The API's more lenient rules are a known limitation (L-01),
  not a failed requirement of this test case.
* **Evidence:**
  * `browser-auth-dashboard.log`: "registration validation catches e-mail, length and mismatch", "registration signs
    in and opens the dashboard", "duplicate e-mail is reported on the e-mail field".
  * `browser-journey.log`: step 2.
  * `browser-coverage-gaps.log`: "TC-01 … (observation)".
  * Java `AuthApiTest` (6/6), `AccountServicePersistenceTest` (10/10); Node `auth.test.mjs`.
  * Screenshot `TC-01-registration-validation-errors-desktop.png`.
* **Execution:** Automated-J, N, B. Manual script M-01 prepared.

## TC-02 — Customer login and logout

* **Objective:** valid credentials sign in; wrong credentials are refused generically; sign-out ends the session on
  both the server and the browser.
* **Preconditions:** a registered customer.
* **Procedure:** wrong password; correct sign-in; sign out; reuse the old token; open the dashboard.
* **Expected:** a generic error with the password cleared; the dashboard; a "Signed out" notice with storage
  cleared; 401 for the old token; redirect to login.
* **Actual result:**
  * A wrong password showed "That e-mail and password don't match an account…" and emptied the password field.
  * A double submit sent one login request.
  * Sign-out showed the confirmation and cleared `sessionStorage`; the old token got **401** from `/api/me`; the
    dashboard then required login.
  * Java confirmed the same generic 401 for a wrong password, an unknown e-mail and a deactivated account.
* **Status:** **Pass.**
* **Evidence:**
  * `browser-auth-dashboard.log`: "wrong password shows a clear error", "sign-out clears the stored session", "the old
    token is rejected by the server", "after sign-out the dashboard requires login".
  * `browser-journey.log`: steps 3 and 15.
  * Java `AuthApiTest` (6/6), `AccountCredentialVerifierTest` (2/2).
  * Screenshot `TC-02-login-failed-wrong-password-mobile.png`.
* **Execution:** Automated-J, N, B. Manual script M-01 prepared.

## TC-03 — Authentication and expired sessions

* **Objective:** unauthenticated and expired access is refused safely, and the customer returns to the requested page
  after signing in.
* **Preconditions:** customer account; for genuine expiry, the application started with
  `--musecafe.session.duration=PT20S`.
* **Procedure:**
  * Open protected pages while signed out.
  * **Genuine expiry (new in T2):** sign in, leave the session idle past its lifetime without logging out or touching
    the token, then use the same token and open a protected page.
  * Try open-redirect values.
* **Expected:** redirects to login with `next`; protected content is never shown; the expired token is refused; the
  "session has ended" notice appears; the customer returns after signing in; unsafe `next` values land on the site.
* **Actual result:**
  * **Genuine expiry:** right after sign-in `/api/me` returned 200 (expiresAt `2026-11-24T17:51:31.039…`). After
    23 s the browser still held the **same, unaltered token** and no logout had been sent, yet the server answered
    **401**. Opening `/orders.html` led to `/login.html?next=%2Forders.html&expired=1` with "Your session has ended",
    and the stale session was cleared. Signing in returned to `/orders.html`.
  * **Protected pages:** all five redirected to login with `next` (site audit, three sizes); protected content stayed
    hidden while the page script was blocked.
  * **Open redirects:** four open-redirect values landed on the dashboard.
* **Status:** **Pass.** Genuine time-based expiry is now verified separately from logout and from invalid-token
  tests.
* **Evidence:**
  * `browser-lifecycle.log`: six "TC-03:" checks.
  * `browser-site-audit.log`: "… requires signing in (and returns there)".
  * `browser-auth-dashboard.log`: "expired session returns to login with next and expired flags", "next=… lands on
    the dashboard".
  * Java `CustomerJourneyEndToEndTest` (9/9, including `unauthenticatedRequestsAre401`); Node `redirect.test.mjs`,
    `api.test.mjs`.
  * Screenshot `TC-03-genuine-session-expiry-login-notice-desktop.png`.
* **Execution:** Automated-J, N, B. Manual script M-02 prepared.

## TC-04 — Menu browsing and filtering

* **Objective:** anyone can browse the menu grouped by category and filter it with mouse or keyboard.
* **Preconditions:** sample menu loaded.
* **Procedure:** open the menu signed out; choose a category; use the keyboard; open a deep link and an unknown
  category; choose *All items*.
* **Expected:** every orderable item in API category order; filtering without a reload, with the URL updated and the
  change announced; keyboard selection; the empty-category state; all categories restored.
* **Actual result:**
  * The public menu showed all 12 orderable items in 4 categories in API order.
  * Choosing Bakery showed only its 3 items without a reload, the URL became `?category=bakery`, and "Showing 3 items
    in Bakery." was announced.
  * The arrow keys, Home and End, then Enter or Space, worked, with a visible focus ring.
  * The deep link and the unknown category both behaved as expected.
* **Status:** **Pass.**
* **Evidence:**
  * `browser-menu.log` (131/131), for example "every API item is shown", "choosing a category shows only that
    category", "filtering does not reload the page", "the change is announced".
  * `browser-journey.log`: step 5.
  * Java `MenuApiTest` (4/4); Node `menu-model.test.mjs`.
  * Screenshots `TC-04-menu-filtered-by-category-desktop.png`, `TC-04-menu-mobile.png`.
* **Execution:** Automated-J, N, B.

## TC-05 — Adding products to the cart

* **Objective:** a signed-in customer adds items; a signed-out visitor is redirected and returned; rapid clicks add
  once.
* **Preconditions:** customer account; menu available.
* **Procedure:** click *Add to cart* while signed out; sign in; add an item; click repeatedly during a slow response.
* **Expected:** redirect with a return destination and nothing sent; back on the menu; a notice with *View cart*; one
  request.
* **Actual result:**
  * Signed out, *Add to cart* went to login with `next=/menu.html?category=…#item-<id>` and made no API call. After
    signing in the customer returned to the same filter, with the item highlighted.
  * Adding showed "… was added to your cart. You now have 1 item." and `GET /api/cart` confirmed quantity 1.
  * Repeated clicks sent one request.
* **Status:** **Pass.**
* **Evidence:**
  * `browser-menu.log`: "signed-out Add to cart redirects to login with the return destination", "success
    notification names the item and cart size", "the item is really in the cart (GET /api/cart)", "repeated clicks
    send one request…".
  * `browser-journey.log`: step 6.
  * Java `CartApiTest` (4/4), `CartConcurrencyTest` (3/3); Node `cart-actions.test.mjs`.
  * Screenshot `TC-05-added-to-cart-notification-desktop.png`.
* **Execution:** Automated-J, N, B.

## TC-06 — Updating item quantities

* **Objective:** quantities change through +, − or a typed number; invalid values are refused; the server's cart is
  authoritative; **the 99-unit maximum is respected through the website (T2).**
* **Preconditions:** a cart with items.
* **Procedure:** +, a typed 5, invalid input, Escape, −, rapid clicks, a failed update; **then type 99, inspect +,
  type 100, and add one more from the menu (T2).**
* **Expected:** updates from the server; invalid input explained and never sent; one request at a time; a failed
  update leaves the quantity unchanged; at 99 no further increase is possible.
* **Actual result:**
  * The earlier behaviours all held (cart suite, 138/138).
  * **Maximum (T2):**
    * typing 99 was accepted by the server ("99 items", $297.00);
    * typing 100 was explained ("at most 99") and **not sent**;
    * adding one more from the menu was **refused by the server** ("A cart line can hold at most 99; it already has
      99") and the line stayed at 99;
    * reaching 99 **with the + button** disabled +.
  * **However, after typing 99 the + button stayed enabled** (FAIL at all three sizes). Pressing it sent no request, an
    "at most 99" explanation appeared, and the quantity stayed 99.
* **Status in the original execution:** **Partially passed.** The quantity limit was enforced everywhere, but the
  website did not disable + after a typed update to 99: defect **DEF-T2-01** (see
  [`known-limitations.md`](known-limitations.md)). It was reported, and its correction was then approved.
* **Evidence (original execution):**
  * `logs/browser-coverage-gaps.log`: "TC-06 …" checks, including the 3 FAIL lines "+ is disabled at 99 after typing
    99 [DEF-T2-01]".
  * `logs/browser-cart.log`: "+ (keyboard) raises the quantity via PUT…", "invalid quantities are explained and never
    sent", "one request at a time while an update runs".
  * Java `CartTest` (5/5), `CartServicePersistenceTest` (5/5); Node `cart-editor.test.mjs`.
  * Screenshot `TC-06-DEF-T2-01-before-fix-desktop.png`, which shows the enabled + at 99.

### TC-06 post-fix verification (DEF-T2-01 corrected)

* **Correction:** `src/main/resources/static/js/pages/cart.js` only (front end; the back end's 1–99 rule is
  unchanged). It adds a page-level guard so that a quantity change, including its re-render, can't overlap another
  one. `setBusy(false)` now restores only controls that `setBusy(true)` disabled. Root cause: see
  [`known-limitations.md`](known-limitations.md#def-t2-01--the--button-stays-enabled-after-typing-the-maximum-quantity-99).
* **Regression checks added** (`coverage-gaps.e2e.mjs`, at desktop, tablet and mobile):
  1. typing 99 and pressing Enter disables + (one request);
  2. clicking + at 99 submits no request and the quantity stays 99;
  3. decreasing to 98 enables + again, and reaching 99 with + disables it again;
  4. pressing Enter three times sends one update, and Enter on the already-confirmed value sends none;
  5. after rapid typed and clicked changes every control matches the server (quantity, + disabled exactly at 99,
     − and Remove enabled, nothing left read-only or busy);
  6. + and − still work from the keyboard (Enter and Space);
  7. after a typed change on an unavailable line, + stays disabled (the same mechanism affected this case);
  8. typing 100 is never sent, and the server still refuses a 100th unit from the menu.
* **The checks detect the defect:** run against the original `cart.js`, the suite failed 7 checks. These were "+ is
  disabled at 99 after typing 99" (3 sizes), "after a typed change on an unavailable line + stays disabled" (3 sizes)
  and the rapid-changes check (mobile).
* **Actual result after the fix:** every check passed at all three sizes (coverage-gaps 60/60). The full rerun also
  passed: Java 219/219, Node 140/140, all nine browser suites 845/845.
* **Final status:** **Pass.** The historical partial result and its evidence above are kept.
* **Evidence (post-fix):**
  * `logs/post-fix/browser-coverage-gaps.log`: all "TC-06 …" checks PASS.
  * `logs/post-fix/browser-coverage-gaps-against-unfixed-code.log`: the same checks against the original code, with
    the 7 FAILs.
  * `logs/post-fix/browser-runner-summary.txt`.
  * Screenshot `TC-06-cart-at-99-after-fix-desktop.png`, which shows + disabled at 99.
* **Execution:** Automated-J, N, B.

## TC-07 — Removing items and clearing the cart

* **Objective:** remove single items or clear the cart, with confirmation; the page changes only after the server
  confirms.
* **Preconditions:** a cart with several items.
* **Procedure:** *Remove* a line; type 0; *Clear cart* and cancel twice; confirm.
* **Expected:** the line is removed on the server; the empty state; a confirmation dialog where cancelling sends
  nothing; `DELETE /api/cart` and an announcement.
* **Actual result:**
  * *Remove* sent `DELETE /api/cart/items/{id}`, the change was announced, and focus was kept.
  * Typing 0 emptied the cart.
  * The dialog said "removes all 3 items"; Escape and *Keep my cart* each sent nothing.
  * Confirming sent `DELETE /api/cart` and announced "Your cart has been cleared".
* **Status:** **Pass.**
* **Evidence:**
  * `browser-cart.log`: "Remove deletes the line on the server", "typing 0 removes the item…", "Clear cart asks for
    confirmation in a modal dialog", "cancelling keeps the cart (no request)", "confirming clears the cart on the
    server".
  * Java `CartTest`, `CartServicePersistenceTest`; Node `cart-editor.test.mjs`.
  * Screenshot `TC-07-clear-cart-confirmation-tablet.png`.
* **Execution:** Automated-J, N, B.

## TC-08 — Checkout eligibility and validation

* **Objective:** checkout only for a non-empty cart of available items, with the reason explained otherwise; the
  server's final check is respected.
* **Preconditions:** an empty cart, a cart with an unavailable item, or a valid cart.
* **Procedure:** open checkout with an empty cart and with an unavailable item; make an item unavailable while the
  page is open, then *Place order*; send invalid keys or card numbers to the API.
* **Expected:** disabled with a reason; refused (409) with no order; 400 with nothing written.
* **Actual result:**
  * Empty cart: "There's nothing to check out" with *Back to your cart*.
  * An unavailable item (made real in the throwaway database) blocked checkout, naming the item.
  * An item made unavailable while the page was open: the server's 409 was explained, no order was created, and the
    attempt was cleared.
  * Java confirmed 400 for a missing or invalid key and for card numbers, with nothing written.
* **Status:** **Pass.**
* **Evidence:**
  * `browser-checkout.log`: "empty cart: checkout explains and offers the way back", "a cart with unavailable items
    cannot be checked out (and says why)", "the server's final check wins: refused, explained, no order".
  * `browser-cart.log`: "empty cart: checkout disabled and explained".
  * Java `OrderServicePersistenceTest` (15/15), `OrderApiTest` (4/4), `PaymentIntegrationTest` (3/3).
  * Screenshots `TC-08-checkout-blocked-unavailable-item-desktop.png`, `TC-08-cart-empty-state-mobile.png` (empty
    cart, original run), `TC-08-cart-empty-checkout-disabled-desktop-post-fix-run.png` (disabled checkout with its
    reason, post-fix run).
* **Execution:** Automated-J, N, B.

## TC-09 — Successful payment

* **Objective:** an approved demonstration payment places and pays the order exactly once.
* **Preconditions:** customer with a valid cart.
* **Procedure:** check the payment options; choose Approved and place the order; click repeatedly during a slow
  response.
* **Expected:** three labelled simulated options and no card field; one request with an `Idempotency-Key`; PAID /
  COMPLETED; the cart emptied; one order.
* **Actual result:**
  * The selector showed `tok_visa`, `tok_decline` and `tok_error`, labelled as simulated, with no text or card fields.
  * One `POST /api/checkout` with `Idempotency-Key: checkout-<uuid>` and body `{"cardToken":"tok_visa"}`.
  * The order was PAID and the cart was empty afterwards.
  * Repeated clicks placed one order with one request.
* **Status:** **Pass.**
* **Evidence:**
  * `browser-checkout.log`: "demonstration payment selector with the three labelled tokens", "payments are explained
    as simulated, with no card field", "one checkout request with a valid Idempotency-Key and the exact body",
    "repeated clicks place one order with one request".
  * `browser-journey.log`: step 10.
  * Java `StubCardPaymentProcessorTest` (4/4).
  * Screenshot `TC-09-checkout-demo-payment-desktop.png`.
* **Execution:** Automated-J, N, B. Manual script M-03 prepared.

## TC-10 — Order confirmation and receipt

* **Objective:** the confirmation shows the number, status, items at historical prices, quantities, total and
  receipt.
* **Preconditions:** a paid order.
* **Procedure:** read the confirmation; reopen the order directly; check historical prices after a price change.
* **Expected:** every value equals the server's order; the order keeps its prices; no payment form.
* **Actual result:**
  * The confirmation's number, Paid status, receipt, item rows and total equalled `GET /api/orders/{id}`; for example
    order `MC-ORD-20261124-44A699C7`, receipt `MC-20261124-7AE99FBC`, total $20.75.
  * Reopening showed the same values and no payment form.
  * Historical prices after a menu price change were verified at service level
    (`OrderServicePersistenceTest.placedOrdersKeepTheirHistoricalPrices`). The website has no way to change prices.
* **Status:** **Pass.**
* **Evidence:**
  * `browser-checkout.log`: "confirmation shows heading, order number, status and receipt", "confirmation lists items
    with historical prices and the server total".
  * `browser-journey.log`: steps 11 and 13.
  * Java `OrderServicePersistenceTest` (15/15), `OrderTest` (4/4); Node `order-model.test.mjs`.
  * Screenshot `TC-10-order-confirmation-receipt-mobile.png`.
* **Execution:** Automated-J, N, B. Manual script M-03 prepared.

## TC-11 — Declined payment and retry

* **Objective:** a decline keeps the order and allows an explicit retry on the same order, never a new order.
* **Preconditions:** customer with a valid cart.
* **Procedure:** pay with Declined; read the order; retry with Approved; lose the answer to a retry.
* **Expected:** HTTP 200 with AWAITING_PAYMENT / FAILED; a retry form and no receipt; one payment request on the same
  order, then PAID with no new order; after a lost answer the order is reloaded.
* **Actual result:**
  * The declined page showed "Declined (simulated)" and a retry form, with no receipt.
  * The retry sent one `POST /api/orders/{id}/payment` and no second checkout; the order count rose by 1 in total and
    the order became PAID.
  * A lost retry answer led to a reload that showed the order as paid.
* **Status:** **Pass.**
* **Evidence:**
  * `browser-checkout.log`: "a declined payment (HTTP 200) shows the declined order with a retry", "retry pays the
    same order via the payment endpoint, no new order", "a lost retry answer reloads the order…".
  * `browser-site-audit.log`: "a failed payment retry does not show a confirmation".
  * Java `OrderConcurrencyTest` (7/7, including `twoSimultaneousPaymentRetriesChargeAtMostOnce`).
  * Screenshot `TC-11-declined-payment-retry-desktop.png`.
* **Execution:** Automated-J, N, B. Manual script M-04 prepared.

## TC-12 — Unknown payment outcome

* **Objective:** an unknown outcome is shown as pending; no automatic retry and no retry offered.
* **Preconditions:** customer with a valid cart.
* **Procedure:** pay with Unknown outcome; read the order; *Check status again*; attempt a retry through the API.
* **Expected:** PAYMENT_PENDING with an explanation (including the staff-resolution limitation); no retry form; the
  status check only reads; the API retry is refused.
* **Actual result:**
  * The pending page explained the situation and mentioned staff resolution, with no retry form.
  * *Check status again* sent no POST and the order stayed `PAYMENT_PENDING`.
  * Java confirmed 409 for a retry, and that repeating the checkout does not start another payment.
* **Status:** **Pass.** Resolving a pending payment has no HTTP endpoint by design (L-04).
* **Evidence:**
  * `browser-checkout.log`: "unknown outcome shows the pending explanation…", "no payment retry is offered for a
    pending payment", "\"Check status again\" only reads the order".
  * `browser-orders.log`: "pending order: shown as pending, never as failed or retryable".
  * Java `CustomerJourneyEndToEndTest` (`anUnknownPaymentOutcomeStaysPending`).
  * Screenshot `TC-12-unknown-outcome-pending-tablet.png`.
* **Execution:** Automated-J, N, B. Manual script M-05 prepared.

## TC-13 — Interrupted checkout and idempotent recovery

* **Objective:** a lost response, a refresh or an expired session never creates a duplicate order, and the customer
  can finish.
* **Preconditions:** customer with a valid cart.
* **Procedure:** lose the checkout answer after the server placed the order, then finish; refresh mid-request; let
  the session expire at *Place order*.
* **Expected:** recovery is offered; the same `Idempotency-Key` returns the same order; exactly one order in each case.
* **Actual result:**
  * After a lost answer the page showed "couldn't confirm" and the recovery panel; the server had placed the order.
    *Finish my checkout* resent the **same key** and returned the same order, so the order count rose by exactly one.
  * A refresh mid-request offered the same attempt and created exactly one order.
  * After session expiry the customer went to login and then finished once.
* **Status:** **Pass.** Recovery from a different browser tab is not supported, by design (L-05).
* **Evidence:**
  * `browser-checkout.log`: "a lost answer is not treated as a failure…", "finishing reuses the same Idempotency-Key
    and returns the same order (no duplicate)", "refresh recovery creates exactly one order", "after signing in again
    the checkout finishes once".
  * Java `OrderServicePersistenceTest`, `OrderConcurrencyTest`; Node `checkout-attempt.test.mjs`, `checkout.test.mjs`.
  * Screenshot `TC-13-interrupted-checkout-recovery-mobile.png`.
* **Execution:** Automated-J, N, B.

## TC-14 — Order history and dashboard consistency

* **Objective:** history and dashboard show the same orders, totals, statuses and receipts as the orders themselves;
  **the dashboard shows the five most recent (T2).**
* **Preconditions:** a customer with orders.
* **Procedure:** open the history and the dashboard and compare them with the orders; **create seven orders and check
  the dashboard (T2).**
* **Expected:** newest first; statuses distinguished; receipts only where issued; identical values; at most five on
  the dashboard.
* **Actual result:**
  * History listed paid, declined and pending orders in the server's order, with the correct statuses and receipts
    only on paid orders.
  * The journey showed the same number, total, statuses and receipt on the confirmation, history, reopened order and
    dashboard.
  * **With 7 orders the dashboard showed exactly 5**, the newest five in order, with totals equal to the server's.
    *View all orders* listed all 7.
* **Status:** **Pass.**
* **Evidence:**
  * `browser-orders.log` (87/87).
  * `browser-coverage-gaps.log`: "TC-14 … with 7 orders the dashboard shows exactly the 5 most recent, newest first",
    "dashboard totals equal the server's", "order history lists all 7".
  * `browser-journey.log`: steps 12–14.
  * Java `DashboardServiceTest` (6/6), `DashboardApiTest` (4/4).
  * Screenshots `TC-14-order-history-statuses-desktop.png`, `TC-14-dashboard-five-of-seven-desktop.png`.
* **Execution:** Automated-J, N, B.

## TC-15 — Customer data isolation

* **Objective:** a customer can never see or pay another customer's orders, cart or dashboard data.
* **Preconditions:** customers A (with orders) and B.
* **Procedure:** as B, open A's order URL; call the order and payment endpoints; open the history and dashboard.
* **Expected:** "Order not found" with nothing shown; 404s; empty data.
* **Actual result:**
  * B saw "Order not found" and none of the order.
  * `GET` and `POST …/payment` on A's order returned **404 / 404**; B's order list was empty (`{"get":404,"pay":404,"list":0}`).
  * B's history was empty.
* **Status:** **Pass.**
* **Evidence:**
  * `browser-site-audit.log`: "another customer's order page says \"Order not found\"…", "the API refuses another
    customer's order (404) and lists none of them", "B's order history is empty".
  * `browser-checkout.log`: "another customer's order is not shown".
  * Java `CustomerJourneyEndToEndTest`, `OrderApiTest`, `DashboardApiTest`, `CartApiTest`.
* **Execution:** Automated-J, B.

## TC-16 — Staff authorization restrictions

* **Objective:** a staff account can browse the menu but use no customer operation, and the website explains why.
* **Preconditions:** a staff (BARISTA) account. The browser test registers an account and changes its role in the
  throwaway database, because there is no staff management in the website.
* **Procedure:** sign in as staff; open each customer page; add to cart; call each customer endpoint.
* **Expected:** an explanation without a retry on every page; "Only customer accounts…"; 403 everywhere.
* **Actual result:**
  * Dashboard, cart, checkout, history and order page each showed a customer-accounts explanation with no retry.
  * Adding to cart said "Only customer accounts…".
  * All six endpoints returned **403** (`403,403,403,403,403,403`).
* **Status:** **Pass.**
* **Evidence:**
  * `browser-site-audit.log`: "a staff account gets an explanation (no retry) on every customer page", "a staff
    account can browse the menu but not add to a cart", "every customer-only endpoint answers 403 to staff".
  * Java `CustomerJourneyEndToEndTest` (`signedInStaffWithoutACustomerProfileGet403`), `DashboardServiceTest`.
* **Execution:** Automated-J, N, B.

## TC-17 — Persistence across sessions

* **Objective:** data survives sign-out and sign-in, and **an application restart (T2)**; old sessions are refused
  after a restart.
* **Preconditions:** a file-based throwaway database.
* **Procedure:** create an account, a paid order and a cart; sign out and in; **stop the application, restart it on
  the same database, reuse the old token, sign in again (T2).**
* **Expected:** data unchanged; the old token refused after the restart.
* **Actual result:**
  * Sign-out and sign-in kept the order unchanged (journey steps 15–16).
  * **Restart (T2):** before it, order `MC-ORD-20261124-C1C2768D` (receipt `MC-20261124-876275CC`) and a 3-unit cart
    existed. The application was stopped (port closed) and started on the same database.
  * The **old in-memory session got 401**, and the website returned the customer to login (`expired=1`).
  * After signing in, the order was listed with the same number, total and receipt; its page showed the same items
    and receipt; the cart was unchanged.
  * Java restart tests also passed.
* **Status:** **Pass.**
* **Evidence:**
  * `browser-lifecycle.log`: seven "TC-17:" checks.
  * `browser-journey.log`: steps 15–16.
  * Java `PersistenceAcrossRestartTest`, `CartPersistenceAcrossRestartTest`, `OrderPersistenceAcrossRestartTest`,
    `JourneyAcrossRestartEndToEndTest` (each 1/1).
  * Screenshot `TC-17-order-history-after-restart-desktop.png`.
* **Execution:** Automated-J, B. The lifecycle suite runs at desktop size only.

## TC-18 — Invalid inputs and error handling

* **Objective:** invalid input is refused clearly; failures show recovery options and are never reported as success.
* **Preconditions:** application running.
* **Procedure:** malformed and invalid API requests; invalid form input; a malformed order link; simulated network
  and server failures on each page.
* **Expected:** JSON error envelopes with the right status; "Order not found"; error states with a working *Try
  again*; no false success.
* **Actual result:**
  * Java confirmed JSON errors for unknown routes, wrong methods, bad bodies and invalid input.
  * A malformed order link showed "Order not found" with no retry.
  * Simulated failures showed error states, and *Try again* recovered on the menu, cart, history and dashboard.
  * A failed add, update, checkout or payment retry was never shown as success.
* **Status:** **Pass.** Website failures are simulated with Playwright request interception, because real outages
  cannot be produced on demand.
* **Evidence:**
  * `browser-site-audit.log`: "a failed add to cart is not reported as added", "a failed cart update leaves the
    quantity unchanged", "a failed checkout is not reported as placed…", "a malformed order link says \"Order not
    found\"…".
  * `browser-menu.log`, `browser-cart.log`, `browser-orders.log`, `browser-auth-dashboard.log`: error state and *Try
    again* checks.
  * Java `ApiRequestMapperTest` (7/7), `ApiGatewayIntegrationTest` (3/3), `AuthApiTest`; Node `api.test.mjs`.
  * Screenshots `TC-18-menu-server-error-mobile.png` (original run),
    `TC-18-menu-server-error-retry-desktop-post-fix-run.png` (error state with *Try again*, post-fix run).
* **Execution:** Automated-J, N, B.

## TC-19 — Unavailable menu items

* **Objective:** unavailable items can't be ordered; items that become unavailable are flagged and block checkout.
* **Preconditions:** an item made unavailable in the throwaway database (real backend, T2).
* **Procedure:** **make an item unavailable and open the menu; add it through the API; make an item unavailable
  after the menu loaded, then click *Add to cart* (T2)**; check the cart and checkout with an unavailable line.
* **Expected:** not offered; refused (409); the card turns unavailable and nothing is added; the cart flags the line,
  excludes it from the subtotal and blocks checkout.
* **Actual result:**
  * **Real backend (T2):** with Cold Brew unavailable, the API and the menu page offered **11 of 12** items (Cold Brew
    absent), and adding it through the API returned **409**.
  * When it became unavailable after the page loaded, *Add to cart* was refused ("has just become unavailable"), the
    card turned "Unavailable" with its button disabled, and nothing reached the cart.
  * **Cart and checkout (real backend):** the line was flagged and could not be raised, the subtotal excluded it,
    checkout was disabled naming the item, and `POST /api/checkout` was refused with 409 until the line was removed.
* **Status:** **Pass.** Note that the live menu hides unavailable items rather than listing them as unavailable
  (L-06).
* **Evidence:**
  * `browser-coverage-gaps.log`: three "TC-19 …" checks per size.
  * `browser-cart.log`: "unavailable line is clearly marked (real backend)", "the subtotal excludes it…", "the server
    itself refuses checkout of this cart (409)".
  * `browser-checkout.log`: "a cart with unavailable items cannot be checked out…".
  * Java `CartApiTest`, `CartServicePersistenceTest`, `MenuApiTest`.
  * Screenshots `TC-19-menu-item-became-unavailable-desktop.png`, `TC-19-cart-unavailable-line-mobile.png`.
* **Execution:** Automated-J, N, B.

## TC-20 — Complete end-to-end customer journey

* **Objective:** the website and backend work together from the landing page to sign-out, with data consistent
  across pages.
* **Preconditions:** packaged application, fresh throwaway database.
* **Procedure:** the 16 steps (matrix TC-20 / `docs/MILESTONE-4-NOTES.md` §1).
* **Expected:** every step succeeds; the order number, items, quantities, prices, totals, statuses and receipt are
  identical across pages and equal to the API; no overflow, token leaks or JavaScript errors.
* **Actual result:**
  * All 16 steps passed at each of the three sizes.
  * Example (desktop): cart total **$20.75 = $7.50 + $9.00 + $4.25**; confirmation `MC-ORD-20261124-44A699C7` with
    receipt `MC-20261124-7AE99FBC`, identical on the history, reopened order and dashboard.
  * After signing out the old token got 401; after signing in again the order was unchanged.
  * No overflow, no token in URLs or the console, nothing in `localStorage`, no JavaScript errors.
* **Status:** **Pass** (automated). A manual walkthrough by a person is pending (M-06).
* **Evidence:**
  * `browser-journey.log` (63/63).
  * Java `CustomerJourneyEndToEndTest.completeCustomerJourneyOverHttp`.
  * Screenshots `TC-20-journey-cart-desktop.png`, `TC-20-journey-confirmation-desktop.png`,
    `TC-20-journey-dashboard-mobile.png`.
* **Execution:** Automated-J, B. Manual script M-06 prepared.
