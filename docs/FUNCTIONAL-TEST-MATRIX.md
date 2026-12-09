# Muse Café — Functional Test Matrix (Milestone 5, Phase T1)

Approved in T1. It covers baseline commit `88d3ca7` (branch `phase-3-frontend`, Milestone 4 approved). It records
**existing** coverage and evidence and the gaps; nothing below claims an outcome that has not been run.

**Results (Phase T2, 2026-11-24):** see [`test-evidence/functional-test-results.md`](test-evidence/functional-test-results.md)
(final: 20 Pass. In the original execution TC-06 was Partially passed because of defect DEF-T2-01, which was then
fixed and verified). The evidence index is
[`test-evidence/README.md`](test-evidence/README.md). The coverage gaps listed at the end of this matrix for TC-03
(genuine expiry), TC-06 (99 limit), TC-14 (five-order limit), TC-17 (browser restart) and TC-19 (real-backend menu)
were closed in T2 by `coverage-gaps.e2e.mjs` and `lifecycle.e2e.mjs`.

## Sources and traceability

* **Code and tests at `88d3ca7`.**
  * 219 Java tests in 42 classes (`src/test/java`).
  * 140 Node unit tests in 14 files (`src/test/js`).
  * 7 Playwright browser suites with 771 checks (`src/test/browser`), each run at desktop 1280×900, tablet 768×1024
    and iPhone 13 emulation.
* **Documentation.** `docs/API-REFERENCE.md`, `docs/END-TO-END-TESTING.md`, and `docs/MILESTONE-2-NOTES.md` to
  `docs/MILESTONE-4-NOTES.md`.
* **Functional components (FC) used for traceability.** The IDs are those of the Deliverable 4 component design:
  FC-01 User & Account Management, FC-02 Menu Management, FC-03 Order Management, FC-04 Payment Management.
  **Correction (Milestone 6 D3):** when this matrix was approved, Deliverable 4 was not in the repository and the cart,
  checkout, order and dashboard features were traced only to their API (e.g. "Cart API"). Deliverable 4 defines FC-03
  Order Management as covering the cart, quantity changes, item removal, total calculation and order submission, so
  the Requirement rows below now name FC-03. Cases that test middleware name the Deliverable 4 middleware component
  (MW-02, MW-04, MW-05, MW-06). Only the component labels changed; the procedures, expectations,
  coverage and recorded results are unchanged.

**Test types**

* **Auto-J:** JUnit 5 / Spring Boot (`mvn clean test`; runs in CI).
* **Auto-N:** Node unit test (`node --test src/test/js/*.test.mjs`; runs in CI).
* **Auto-B:** Playwright browser test against the packaged jar on a throwaway database (`tools/run-browser-tests.sh`;
  run locally, **not** in CI).
* **Manual:** performed and recorded by a person. **No manual execution of the website has been recorded so far.** *(Update, 8 Dec 2026: Jada Rivera executed parts of M-01 and M-03–M-06 manually in Safari on macOS; M-02 was not executed manually. One defect, DEF-M-01, was found. See [`test-evidence/manual-safari/`](test-evidence/manual-safari/README.md).)*
  The only recorded manual run is the Milestone 2 API run with `curl` in `docs/END-TO-END-TESTING.md`.

**Evidence currently available**

* **E1:** GitHub Actions run #20 on `88d3ca7`, success. The log shows Java 219/0 failures and Node 140/0 failures,
  and the job uploaded a `surefire-reports` artifact, which is subject to GitHub's artifact retention period.
  Earlier runs #13–#19 passed on their commits.
* **E2:** `docs/MILESTONE-4-NOTES.md` records the browser results (771/771 in one `tools/run-browser-tests.sh` run;
  the journey and audit suites run 3 times). This is a written record only: the raw logs and screenshots were written
  to `target/` and a temporary working folder, and are **not committed**.
* **E3:** `docs/MILESTONE-3-NOTES.md` (F2–F6) records each browser suite's results and the defects found.
* **E4:** `docs/END-TO-END-TESTING.md` records the Milestone 2 automated end-to-end classes and one recorded manual
  API run with `curl`.

## Matrix

### TC-01 — Customer registration

| | |
|---|---|
| Requirement | FC-01 User & Account Management: register a customer account (`POST /api/accounts`) |
| Objective | A visitor can create an account; valid data is stored, invalid or duplicate data is refused with a clear message, and the new customer is signed in |
| Preconditions | Application running; e-mail not yet registered |
| Procedure | 1. Open `/login.html#register`. 2. Submit the empty form, then a malformed e-mail, a 5-character password and a mismatched confirmation. 3. Submit valid first name, last name, e-mail and password (8+ characters, confirmed). 4. Register the same e-mail again (in a different case). |
| Expected | 2: field errors, focus on the first invalid field, nothing sent. 3: account created, signed in automatically, dashboard greets the customer. 4: "An account with this e-mail already exists" on the e-mail field; no second account |
| Automated coverage | **Auto-J:** `web/AuthApiTest.registerLoginMeLogoutJourney`, `registrationValidationIsReportedAs400`; `account/service/AccountServicePersistenceTest.registrationIsCommittedWithHashedPasswordAndProfile`, `duplicateRegistrationIsRejected`, `failureAfterTheInsertRollsBackTheRegistration`. **Auto-N:** `auth.test.mjs` registration validation (4 tests), `registerAndSignIn…`, `duplicate registration is reported on the e-mail field…`, `account created but automatic sign-in fails…`. **Auto-B:** `auth-dashboard`: "registration validation catches e-mail, length and mismatch", "registration signs in and opens the dashboard", "duplicate e-mail is reported on the e-mail field"; `journey` step 2 |
| Evidence | E1 (Java, Node), E2/E3 (browser) |
| Missing verification | (a) No manual execution recorded. (b) **Finding:** the server only requires non-blank fields; the 8-character password and e-mail format rules are enforced by the website, not the API (documented in Milestone 3 F2). No test records the API's behaviour for a 1-character password or a malformed e-mail. This should be documented as an observed limitation, not changed in this milestone |

### TC-02 — Customer login and logout

| | |
|---|---|
| Requirement | FC-01: sign in (`POST /api/auth/login`), identify (`GET /api/me`), sign out (`POST /api/auth/logout`) |
| Objective | Valid credentials sign in; wrong ones are refused generically; signing out ends the session on the server and in the browser |
| Preconditions | Registered customer account |
| Procedure | 1. Sign in with a wrong password, then with an unknown e-mail. 2. Sign in correctly. 3. Sign out. 4. Reuse the old token against a protected endpoint. 5. Open the dashboard. |
| Expected | 1: same generic message, password field cleared, nothing stored. 2: dashboard with "Hello, <name>". 3: "Signed out" notice, session storage cleared. 4: 401. 5: redirected to login |
| Automated coverage | **Auto-J:** `AuthApiTest.registerLoginMeLogoutJourney`, `wrongPasswordUnknownEmailAndDeactivatedAccountGiveTheSameGeneric401`, `missingOrMalformedCredentialsAre401AndMissingLoginFieldsAre400`; `AccountCredentialVerifierTest`. **Auto-N:** `auth.test.mjs` "signIn stores the session…", "failed login: friendly message…", "a failure after login (GET /me) leaves no half-signed-in session". **Auto-B:** `auth-dashboard`: "wrong password shows a clear error", "double submit sends one login request…", "sign-out clears the stored session", "the old token is rejected by the server"; `journey` steps 3, 15 |
| Evidence | E1, E2/E3 |
| Missing verification | No manual execution recorded |

### TC-03 — Authentication and expired sessions

| | |
|---|---|
| Requirement | FC-01 / security: protected pages and endpoints require a valid session; an expired session leads back to login and then to the requested page |
| Objective | Unauthenticated and expired access is refused safely, and the customer returns to where they were |
| Preconditions | Customer account. For true expiry: the application started with a short `musecafe.session.duration` |
| Procedure | 1. Signed out, open each protected page (dashboard, cart, checkout, orders, order). 2. Sign in and confirm the return to that page. 3. Let the session expire, then load a protected page and act on one (e.g. *Place order*). 4. Try open-redirect values in `?next=`. |
| Expected | 1: redirect to `/login.html?next=<page>`; protected content is never shown. 2: back on the requested page. 3: "Your session has ended", session cleared, return after signing in; a checkout attempt is kept for safe recovery. 4: always lands on the site (dashboard) |
| Automated coverage | **Auto-J:** `e2e/CustomerJourneyEndToEndTest.unauthenticatedRequestsAre401` (12 endpoints plus a forged token). **Auto-N:** `api.test.mjs` "401 with a token clears the session…"; `redirect.test.mjs` (6 tests); `auth.test.mjs` "session expiry…". **Auto-B:** `auth-dashboard` "expired session returns to login with next and expired flags", "next=… lands on the dashboard"; `site-audit` "<page> requires signing in (and returns there)"; `checkout` "an expired session goes to login, returning to checkout"; `orders` "an expired session returns to login…" |
| Evidence | E1, E2/E3 |
| Missing verification | **Gap:** every expiry test uses a forged or invalidated token. **No test lets a real session reach its time limit.** This is testable without code changes by starting the jar with `--musecafe.session.duration=PT20S`. No manual execution recorded |

### TC-04 — Menu browsing and filtering

| | |
|---|---|
| Requirement | FC-02 Menu Management: public menu (`GET /api/menu`) |
| Objective | Anyone can browse the menu grouped by category, and filter it by category with mouse or keyboard |
| Preconditions | Sample menu loaded (development data) |
| Procedure | 1. Open `/menu.html` signed out. 2. Choose a category. 3. Use the arrow keys, Home and End, then Enter or Space in the filter bar. 4. Open `?category=<slug>` directly, then an unknown category. 5. Choose *All items*. |
| Expected | 1: every orderable item, one section per category in API order, name, price, "Available". 2: only that category, no reload, URL updated, change announced. 3: focus moves and selects. 4: filtered view; empty-category state with *Show all items*. 5: every category |
| Automated coverage | **Auto-J:** `web/MenuApiTest.menuIsPublicOrderedAndPricesAreExactTwoDecimalStrings`, `anInvalidTokenDoesNotBlockThePublicMenu…`; `menu/service/MenuServicePersistenceTest.createdItemsAreListedWithCategoryNamesAndExactPrices`. **Auto-N:** `menu-model.test.mjs` (11 tests). **Auto-B:** `menu`: "menu is public…", "every API item is shown", "one section per category, in API order", "choosing a category shows only that category", "filtering does not reload the page", "ArrowRight moves to the next filter", "an empty category shows the empty-category state", and others; `journey` step 5 |
| Evidence | E1, E2/E3 |
| Missing verification | No manual execution recorded |

### TC-05 — Adding products to the cart

| | |
|---|---|
| Requirement | FC-03 Order Management (add to cart): `POST /api/cart/items` |
| Objective | A signed-in customer adds items; a signed-out visitor is sent to login and brought back; repeated clicks add once |
| Preconditions | Customer account; menu available |
| Procedure | 1. Signed out, click *Add to cart*. 2. Sign in. 3. Add an item, then add the same item again. 4. Click *Add to cart* several times quickly during a slow response. |
| Expected | 1: login with a return to the same menu filter and item; nothing sent. 2: back on the menu, item highlighted. 3: "<item> was added… You now have N items", *View cart*; quantities merge on the server. 4: one request |
| Automated coverage | **Auto-J:** `web/CartApiTest.fullCartJourneyWithCurrentPricesAsExactStrings`, `onlySignedInCustomersHaveACart…`; `cart/service/CartServicePersistenceTest.addingCreatesTheCartMergesQuantities…`; `cart/service/CartConcurrencyTest` (3 tests). **Auto-N:** `cart-actions.test.mjs` (11 tests). **Auto-B:** `menu`: "signed-out Add to cart redirects to login with the return destination", "after signing in the customer is back on the menu…", "success notification names the item and cart size", "the item is really in the cart (GET /api/cart)", "repeated clicks send one request…"; `journey` step 6 |
| Evidence | E1, E2/E3 |
| Missing verification | No manual execution recorded |

### TC-06 — Updating item quantities

| | |
|---|---|
| Requirement | FC-03 Order Management (change quantities): `PUT /api/cart/items/{menuItemId}` (0–99) |
| Objective | Quantities change through +, −, or a typed number; invalid values are refused; the server's cart is authoritative |
| Preconditions | Cart with at least two items |
| Procedure | 1. Press + (with the keyboard). 2. Type 5 and press Enter. 3. Type "abc", "100" and "-1". 4. Press Escape. 5. Press −. 6. Press + twice quickly during a slow response. 7. Make an update fail (server error). |
| Expected | 1–2, 5: quantity and line total updated from the server, change announced, focus kept. 3: explanation under the line, nothing sent. 4: confirmed value restored. 6: one request. 7: quantity unchanged, "your cart wasn't changed" |
| Automated coverage | **Auto-J:** `cart/model/CartTest.quantitiesMustStayWithinOneToNinetyNine`; `CartServicePersistenceTest.quantityRulesAndMissingLines`; `CartApiTest.invalidInputIsRejected`; `CartConcurrencyTest.concurrentAddsAndQuantityChangesSerialiseWithoutLostUpdates`. **Auto-N:** `cart-editor.test.mjs` (increase, decrease, typed, 99 limit, busy, errors); `cart-model.test.mjs` "quantity validation: whole numbers 0–99". **Auto-B:** `cart`: "+ (keyboard) raises the quantity via PUT…", "typing a quantity and pressing Enter updates it", "invalid quantities are explained and never sent", "Escape restores…", "one request at a time while an update runs", "a failed update leaves the quantity unchanged…"; `journey` step 7 |
| Evidence | E1, E2/E3 |
| Missing verification | (a) The 99 upper limit in the browser (+ disabled at 99) is unit-tested only; there is no browser check. (b) No manual execution recorded |

### TC-07 — Removing items and clearing the cart

| | |
|---|---|
| Requirement | FC-03 Order Management (remove items): `DELETE /api/cart/items/{id}`, `PUT … quantity 0`, `DELETE /api/cart` |
| Objective | Items can be removed individually or all at once; clearing asks for confirmation; the page changes only after the server confirms |
| Preconditions | Cart with several items |
| Procedure | 1. *Remove* one line. 2. Type 0 on the last line. 3. Refill; *Clear cart*, then cancel (Escape, then *Keep my cart*). 4. *Clear cart* and confirm. |
| Expected | 1: line gone on the server, announced, focus not lost. 2: empty-cart state. 3: dialog "removes all N items"; cancelling sends nothing. 4: `DELETE /api/cart`, empty cart, "Your cart has been cleared" |
| Automated coverage | **Auto-J:** `cart/model/CartTest.zeroRemovesALineAndMissingLinesAreNotFound`; `CartServicePersistenceTest.clearingEmptiesTheCartAndCustomersNeverShareCarts`. **Auto-N:** `cart-editor.test.mjs` "remove uses DELETE…", "clear uses DELETE /api/cart…". **Auto-B:** `cart`: "Remove deletes the line on the server", "typing 0 removes the item; the empty cart follows", "Clear cart asks for confirmation in a modal dialog", "cancelling keeps the cart (no request)", "confirming clears the cart on the server" |
| Evidence | E1, E2/E3 |
| Missing verification | No manual execution recorded |

### TC-08 — Checkout eligibility and validation

| | |
|---|---|
| Requirement | FC-03 Order Management (order submission): `POST /api/checkout` (`Idempotency-Key` header, `cardToken`); 409 for an empty cart or unavailable items |
| Objective | Checkout is offered only for a non-empty cart of available items, the reason is explained otherwise, and the server's final check is respected |
| Preconditions | Customer; empty cart / cart with an unavailable item / valid cart |
| Procedure | 1. Open the cart and checkout with an empty cart. 2. With an unavailable item in the cart. 3. Make an item unavailable while the checkout page is open, then *Place order*. 4. API: checkout without an `Idempotency-Key`, with a card number, with an invalid key. |
| Expected | 1–2: checkout disabled, reason stated, way back to the cart. 3: refused (409), explained, no order. 4: 400 with no record written; card numbers are never accepted |
| Automated coverage | **Auto-J:** `OrderServicePersistenceTest.anEmptyCartCannotBeCheckedOut`, `anUnavailableItemBlocksCheckoutAndChangesNothing`, `invalidKeysAndCardNumbersAreRejectedBeforeAnythingIsWritten`; `web/OrderApiTest.validationErrorsAndTheIdempotencyKeyComesOnlyFromTheHeader`; `e2e/CustomerJourneyEndToEndTest.checkoutWithAnUnavailableItemAndWithAnEmptyCart`; `payment/PaymentIntegrationTest.cardNumbersAreRejected`. **Auto-N:** `cart-model.test.mjs` "checkout eligibility"; `checkout.test.mjs` "checkout eligibility comes from the cart…", "cart refusals (409) clear the key…". **Auto-B:** `cart` "empty cart: checkout disabled and explained", "checkout is disabled and the reason names the item"; `checkout` "a cart with unavailable items cannot be checked out…", "the server's final check wins: refused, explained, no order" |
| Evidence | E1, E2/E3 |
| Missing verification | No manual execution recorded |

### TC-09 — Successful payment

| | |
|---|---|
| Requirement | FC-04 Payment Management (simulated processor, `tok_visa`); FC-03 checkout |
| Objective | An approved demonstration payment places and pays the order exactly once |
| Preconditions | Customer with a valid cart |
| Procedure | 1. Open checkout; confirm the three labelled demonstration options and that no card field exists. 2. Choose "Approved payment" and *Place order*. 3. Click *Place order* repeatedly during a slow response. |
| Expected | 1: `tok_visa`, `tok_decline`, `tok_error` labelled as simulated. 2: one `POST /api/checkout` with an `Idempotency-Key`; order PAID, payment COMPLETED; cart emptied. 3: one request, one order |
| Automated coverage | **Auto-J:** `OrderServicePersistenceTest.successfulCheckoutPaysCopiesTheCartAndIssuesAReceipt`; `OrderApiTest.checkoutConfirmationAndOrderHistory`; `middleware/payment/StubCardPaymentProcessorTest` (4 tests); `e2e/CustomerJourneyEndToEndTest.completeCustomerJourneyOverHttp`. **Auto-N:** `checkout.test.mjs` "successful checkout: exact request…", "duplicate submits while a checkout runs send one request", "payment options are exactly the three documented demonstration tokens". **Auto-B:** `checkout`: "demonstration payment selector with the three labelled tokens", "payments are explained as simulated, with no card field", "approved payment opens the confirmation", "one checkout request with a valid Idempotency-Key and the exact body", "repeated clicks place one order with one request"; `journey` step 10 |
| Evidence | E1, E2/E3 |
| Missing verification | No manual execution recorded |

### TC-10 — Order confirmation and receipt

| | |
|---|---|
| Requirement | FC-03 Order Management (order record): `GET /api/orders/{id}`; FC-04 receipt |
| Objective | The confirmation shows the order number, status, items at their historical prices, quantities, the total and the receipt number |
| Preconditions | A paid order |
| Procedure | 1. After a paid checkout, read the confirmation. 2. Change a menu price (service level), then reopen the order. 3. Open `/order.html?id=<id>` directly after signing in. |
| Expected | 1: number, Paid, receipt, items, quantities and total equal the server's order; the outcome is announced. 2: the order keeps its historical prices. 3: same details; no payment form |
| Automated coverage | **Auto-J:** `OrderServicePersistenceTest.placedOrdersKeepTheirHistoricalPrices`, `successfulCheckout…IssuesAReceipt`; `order/model/OrderTest`. **Auto-N:** `order-model.test.mjs` "paid order: number, status, historical prices, totals, receipt", "the total is the server's, never re-added". **Auto-B:** `checkout`: "confirmation shows heading, order number, status and receipt", "confirmation lists items with historical prices and the server total", "the outcome is announced in a live region", "after login the customer sees that order"; `journey` steps 11, 13 |
| Evidence | E1, E2/E3 |
| Missing verification | Historical prices after a menu price change are verified at service level only (there is no website way to change prices); no manual execution recorded |

### TC-11 — Declined payment and retry

| | |
|---|---|
| Requirement | FC-04: `tok_decline`; `POST /api/orders/{id}/payment` |
| Objective | A declined payment keeps the order and allows an explicit retry on the same order, never a new order |
| Preconditions | Customer with a valid cart |
| Procedure | 1. Place an order with "Declined payment". 2. Read the order page. 3. Retry with "Approved payment". 4. Try to pay the paid order again (API). 5. Lose the answer to a retry (network), then view the order. |
| Expected | 1: HTTP 200, order AWAITING_PAYMENT, payment FAILED ("Declined (simulated)"). 2: declined explanation, retry form, no receipt. 3: one payment request on the same order; order PAID; no new order. 4: 409 "already been paid". 5: the order is reloaded and shown as the server has it |
| Automated coverage | **Auto-J:** `OrderServicePersistenceTest.aDeclinedPaymentCanBeRetriedAndTheOrderIsThenPaid`, `aPaidOrderCanNeverBeChargedAgain`; `OrderApiTest.declineThenRetryAndPendingProtectionOverHttp`; `e2e/CustomerJourneyEndToEndTest.declinedPaymentFollowedByASuccessfulRetry`; `OrderConcurrencyTest.twoSimultaneousPaymentRetriesChargeAtMostOnce`. **Auto-N:** `checkout.test.mjs` "declined payment is HTTP 200…", "retry uses POST /api/orders/{id}/payment…", "retry errors…", "duplicate retries…". **Auto-B:** `checkout`: "a declined payment (HTTP 200) shows the declined order with a retry", "retry pays the same order via the payment endpoint, no new order", "a lost retry answer reloads the order…"; `site-audit` "a failed payment retry does not show a confirmation" |
| Evidence | E1, E2/E3 |
| Missing verification | No manual execution recorded |

### TC-12 — Unknown payment outcome

| | |
|---|---|
| Requirement | FC-04: `tok_error` (the processor never answers) |
| Objective | An unknown outcome is shown as pending; nothing is retried automatically and no retry is offered |
| Preconditions | Customer with a valid cart |
| Procedure | 1. Place an order with "Unknown payment outcome". 2. Read the order page. 3. *Check status again*. 4. API: retry the payment; repeat the checkout with the same key. |
| Expected | 1–2: PAYMENT_PENDING; explanation that the customer should not pay again and that staff resolution isn't available through the website; no retry form. 3: read only (no POST). 4: 409 "unknown outcome…"; repeating the checkout does not start another payment |
| Automated coverage | **Auto-J:** `OrderServicePersistenceTest.anUnknownOutcomeIsPendingIsNeverRetriedAutomaticallyAndIsReconciledOnceResolved`, `aPendingPaymentResolvedAsDeclinedAllowsARetry`; `e2e/CustomerJourneyEndToEndTest.anUnknownPaymentOutcomeStaysPending`; `OrderApiTest.declineThenRetryAndPendingProtectionOverHttp`. **Auto-N:** `checkout.test.mjs` "unknown payment outcome: placed with a pending outcome, no retry offered"; `order-model.test.mjs` "pending order…"; `orders-model.test.mjs` "a pending payment is never described as failed or safe to retry". **Auto-B:** `checkout`: "unknown outcome shows the pending explanation…", "no payment retry is offered for a pending payment", "\"Check status again\" only reads the order"; `orders` "pending order: shown as pending, never as failed or retryable" |
| Evidence | E1, E2/E3 |
| Missing verification | Resolving a pending payment is service-level only (there is no HTTP endpoint, by design); no manual execution recorded |

### TC-13 — Interrupted checkout and idempotent recovery

| | |
|---|---|
| Requirement | FC-03 / FC-04: checkout idempotency (`Idempotency-Key`; a repeat returns the existing order; no double charge) |
| Objective | A lost response, a refresh mid-request or an expired session never produces a duplicate order or payment, and the customer can finish safely |
| Preconditions | Customer with a valid cart |
| Procedure | 1. *Place order*; the server places the order but the browser loses the answer. 2. *Finish my checkout*. 3. Repeat with a page refresh while the request is in progress. 4. Repeat with an expired session at *Place order*. |
| Expected | 1: "couldn't confirm" plus a recovery panel; the order exists on the server. 2: the same `Idempotency-Key` is resent; the same order is returned; the order count rises by exactly one. 3: after the refresh the same attempt is offered; exactly one order. 4: login, then recovery once |
| Automated coverage | **Auto-J:** `OrderServicePersistenceTest.repeatingACheckoutKeyReturnsTheSameOrderAndNeverChargesTwice`, `anInterruptionAfterTheOrderCommitIsRecoveredByRepeatingTheCheckout`, `anInterruptionAfterThePaymentIsRepairedFromThePaymentRecord`; `OrderConcurrencyTest` (7 tests, e.g. `twoSimultaneousCheckoutsWithTheSameKeyCreateOneOrderAndOnePayment`); `e2e/CustomerJourneyEndToEndTest.duplicateCheckoutRequestsWithTheSameKeyCreateOneOrder`. **Auto-N:** `checkout-attempt.test.mjs` (7 tests); `checkout.test.mjs` "network failure: … the key is kept and reused", "a refresh mid-checkout…", "5xx and 'already in progress' 409 keep the key", "401 keeps the attempt…". **Auto-B:** `checkout`: "a lost answer is not treated as a failure…", "the server did place the order…", "finishing reuses the same Idempotency-Key and returns the same order (no duplicate)", "after a refresh mid-checkout the same attempt is offered", "refresh recovery creates exactly one order", "after signing in again the checkout finishes once" |
| Evidence | E1, E2/E3 |
| Missing verification | Recovery from a different browser tab is not supported, by design (the attempt is kept per tab); this is documented, not tested. No manual execution recorded |

### TC-14 — Order history and dashboard consistency

| | |
|---|---|
| Requirement | FC-03 Order Management: `GET /api/orders` (newest first); FC-01 + FC-03 customer dashboard: `GET /api/dashboard` (5 most recent) |
| Objective | Order history and the dashboard show the same orders, totals, statuses and receipts as the order itself |
| Preconditions | Customer with paid, declined and pending orders |
| Procedure | 1. Open Order history. 2. Open the dashboard. 3. Compare each order's number, date, total, order status, payment status and receipt with its order page and the API. 4. *View order* from the history. |
| Expected | 1: newest first, statuses distinguished (Paid / Awaiting payment + Declined / Payment pending), receipts only where issued. 2: the same recent orders. 3: identical everywhere. 4: the existing order page opens |
| Automated coverage | **Auto-J:** `OrderServicePersistenceTest.ordersAreListedNewestFirstWithTheirPayments`; `dashboard/DashboardServiceTest.theFiveMostRecentOrdersAreShownNewestFirstWithReceipts`, `orderStatusFollowsPaymentReconciliation`; `web/DashboardApiTest.cartAndRecentOrdersWithExactMoneyStrings`. **Auto-N:** `orders-model.test.mjs` (10 tests); `dashboard-model.test.mjs` (6 tests). **Auto-B:** `orders` (87 checks, e.g. "multiple orders are listed in the server's newest-first order", "receipt numbers only where the server issued one", "View order (keyboard) opens the existing order page"); `auth-dashboard` "recent orders listed newest first with status"; `journey` steps 12–14 (cross-page equality) |
| Evidence | E1, E2/E3 |
| Missing verification | The dashboard's limit of five orders is unit- and service-tested but not checked in a browser with more than five orders. No manual execution recorded |

### TC-15 — Customer data isolation

| | |
|---|---|
| Requirement | MW-04 Authentication, Session & Authorization with FC-01: the customer always comes from the session; another customer's orders are indistinguishable from missing ones |
| Objective | A customer can never see or pay another customer's order, cart or dashboard data |
| Preconditions | Customers A (with orders) and B |
| Procedure | 1. As B, open A's order URL. 2. As B, call `GET /api/orders/{A's id}` and `POST …/payment`. 3. As B, open the history and dashboard. 4. Try passing a customer or cart id in requests. |
| Expected | 1: "Order not found", nothing of the order shown. 2: 404 for both. 3: empty. 4: ignored; the session decides |
| Automated coverage | **Auto-J:** `e2e/CustomerJourneyEndToEndTest.customersCannotAccessOtherCustomersOrders`; `OrderApiTest.onlyTheOwnerCanSeeOrPayAnOrder`; `OrderServicePersistenceTest.customersCanOnlySeeAndPayTheirOwnOrders`; `DashboardApiTest.eachCustomerSeesOnlyTheirOwnDashboardWhateverTheRequestSays`; `CartApiTest.onlySignedInCustomersHaveACartAndTheCustomerAlwaysComesFromTheSession`; `CartServicePersistenceTest.clearingEmptiesTheCartAndCustomersNeverShareCarts`. **Auto-B:** `checkout` "another customer's order is not shown"; `site-audit`: "another customer's order page says \"Order not found\"…", "the API refuses another customer's order (404)…", "B's order history is empty" |
| Evidence | E1, E2 |
| Missing verification | No manual execution recorded |

### TC-16 — Staff authorization restrictions

| | |
|---|---|
| Requirement | MW-04 / FC-01 role check: customer-only operations require the CUSTOMER role and a customer profile; others get 403 |
| Objective | A staff account can browse the public menu but cannot use any customer operation, and the website explains why |
| Preconditions | A staff account (BARISTA role). The website has no staff management; tests create one through the service layer (Java) or by changing a role in the throwaway database (browser) |
| Procedure | 1. Sign in as staff. 2. Open the dashboard, cart, checkout, order history and an order page. 3. Add to cart from the menu. 4. Call each customer endpoint. |
| Expected | 2: an explanation on every page, no retry. 3: "Only customer accounts…". 4: 403 for cart, add, checkout, orders, order and dashboard |
| Automated coverage | **Auto-J:** `e2e/CustomerJourneyEndToEndTest.signedInStaffWithoutACustomerProfileGet403`; `DashboardApiTest.unauthenticatedIs401AndNonCustomersAre403`; `DashboardServiceTest.anAccountWithoutACustomerProfileHasNoDashboard`; `AccountServicePersistenceTest.staffCreationAndRoleChangesUseStoredAdministratorState`. **Auto-N:** `cart-actions.test.mjs` / `cart-editor.test.mjs` / `checkout.test.mjs` (403 messages). **Auto-B:** `site-audit`: "a staff account gets an explanation (no retry) on every customer page", "a staff account can browse the menu but not add to a cart", "every customer-only endpoint answers 403 to staff"; `orders` / `auth-dashboard` (mocked 403) |
| Evidence | E1, E2 |
| Missing verification | Staff screens do not exist (out of scope). No manual execution recorded |

### TC-17 — Persistence across sessions

| | |
|---|---|
| Requirement | MW-05 Data Access Layer and MW-06 Transaction & Concurrency Manager (H2 file database, Milestones 1/2): accounts, carts and orders survive sign-out and application restarts |
| Objective | Data entered by a customer is still there after signing out and in, and after the application restarts |
| Preconditions | File-based database |
| Procedure | 1. Register, fill a cart, place an order. 2. Sign out and sign in. 3. Restart the application. 4. Sign in again; check the account, cart and order history. |
| Expected | 2–4: the account signs in; the cart contents and the order (number, total, receipt) are unchanged; the old session token no longer works after the restart (sessions are in memory) |
| Automated coverage | **Auto-J:** `PersistenceAcrossRestartTest.registrationSurvivesAnApplicationRestart`; `CartPersistenceAcrossRestartTest.cartContentsSurviveAnApplicationRestart`; `OrderPersistenceAcrossRestartTest.ordersAndHistorySurviveAnApplicationRestart`; `e2e/JourneyAcrossRestartEndToEndTest.cartAndOrderHistorySurviveARestart` (over HTTP). **Auto-B:** `journey` steps 15–16 (sign out and in; the order is unchanged); `auth-dashboard` "signing in again returns to the requested page" |
| Evidence | E1, E2, E4 |
| Missing verification | **Gap:** no browser-level test restarts the application (restarts are verified over HTTP in Java). The effect of a restart on a signed-in website user (401, then sign-in) is not exercised end to end. No manual execution recorded |

### TC-18 — Invalid inputs and error handling

| | |
|---|---|
| Requirement | MW-02 Web Routing & Controller Layer: API conventions (400/401/404/405/409/413/415 error envelope); website error states |
| Objective | Invalid input is refused with clear messages; network and server failures show recovery options and are never reported as success |
| Preconditions | Application running |
| Procedure | 1. API: malformed JSON, unknown route, wrong method, oversized body, wrong content type, malformed UUID. 2. Website: invalid form input (TC-01, TC-06). 3. Malformed order link. 4. Simulated network and server failures on the menu, dashboard, cart, checkout, history and order pages. |
| Expected | 1: JSON error envelope with the right status. 3: "Order not found". 4: an error state with *Try again* that recovers; a failed add, update, checkout or retry is never shown as a success |
| Automated coverage | **Auto-J:** `AuthApiTest.unknownRoutesWrongMethodsAndBadBodiesAreReportedAsJson`; `web/ApiRequestMapperTest` (7 tests); `web/ApiGatewayIntegrationTest`; `CartApiTest.invalidInputIsRejected`; `MenuApiTest…OtherMethodsAre405`. **Auto-N:** `api.test.mjs` (error envelope, network, non-JSON). **Auto-B:** `site-audit`: "a failed add to cart is not reported as added", "a failed cart update leaves the quantity unchanged", "a failed checkout is not reported as placed…", "a malformed order link says \"Order not found\""; network/server error and *Try again* checks in the `menu`, `cart`, `orders` and `auth-dashboard` suites |
| Evidence | E1, E2/E3 |
| Missing verification | Website failures are simulated with Playwright route interception (by design: real outages can't be produced on demand). No manual execution recorded |

### TC-19 — Unavailable menu items

| | |
|---|---|
| Requirement | FC-02: availability; FC-03 cart refuses unavailable items (409) |
| Objective | Unavailable items can't be ordered; an item that becomes unavailable is flagged in the cart, excluded from the subtotal and blocks checkout until removed |
| Preconditions | An item marked unavailable (service level, or in the throwaway database) |
| Procedure | 1. Menu: an unavailable item. 2. Add an item that has just become unavailable. 3. Cart containing an item that became unavailable: try to raise, lower and remove it, and check out. |
| Expected | 1: shown as unavailable, button disabled, never sent. 2: refused (409) and the card turns unavailable. 3: flagged, can't be raised, can be lowered or removed, excluded from the subtotal, checkout disabled and refused by the server (409) until it is removed |
| Automated coverage | **Auto-J:** `MenuApiTest.unavailableAndRetiredItemsAreNotListed`; `CartApiTest.unavailableItemsAreRejectedOnAddAndFlaggedWhenTheyBecomeUnavailable`; `CartServicePersistenceTest.unknownUnavailableAndRetiredItemsCannotBeAdded`, `anItemThatBecomesUnavailableIsShownNotOrderableAndCanOnlyBeLoweredOrRemoved`; `MenuServicePersistenceTest.priceAvailabilityAndRetirementChangesArePersisted`. **Auto-N:** `menu-model.test.mjs` availability; `cart-actions.test.mjs` "unavailable items are never sent…", "409 … mark the item unavailable"; `cart-model.test.mjs` / `cart-editor.test.mjs` unavailable lines. **Auto-B:** `cart` (real backend via H2): "unavailable line is clearly marked (real backend)", "its quantity can't be raised", "the subtotal excludes it…", "the server itself refuses checkout of this cart (409)"; `checkout` (real backend via H2); `menu`: unavailable item and 409 (**mocked**) |
| Evidence | E1, E2/E3 |
| Missing verification | **Note:** the live menu endpoint never returns unavailable items (it lists orderable items only). The menu page's unavailable state and the add-time 409 are therefore browser-tested with mocked responses only. They could be exercised on the real backend through the throwaway database, as the cart and checkout tests already do. No manual execution recorded |

### TC-20 — Complete end-to-end customer journey

| | |
|---|---|
| Requirement | FC-01 to FC-04: the whole customer journey (Login → Dashboard → Menu → Cart → Checkout → Order Confirmation → History) |
| Objective | The website and backend work together from landing page to sign-out, with consistent data across pages |
| Preconditions | Packaged application, fresh throwaway database |
| Procedure | The 16 steps in `docs/MILESTONE-4-NOTES.md` §1: open, register, sign in, dashboard, filter the menu, add three items, change quantities, review the total, checkout, approved payment, confirmation, history, reopen, dashboard, sign out, sign in again |
| Expected | Every step succeeds; the order number, items, quantities, prices, totals, statuses and receipt are identical across pages and equal to the API; no overflow, token leaks or JavaScript errors |
| Automated coverage | **Auto-B:** `journey.e2e.mjs` (63 checks at three sizes). **Auto-J:** `e2e/CustomerJourneyEndToEndTest.completeCustomerJourneyOverHttp` (API level). Supporting: `site-audit.e2e.mjs` (129 checks) |
| Evidence | E2 (journey 63/63 ×3; 771/771 in one runner execution), E1 (Java), E4 (Milestone 2 API journey, automated and one manual `curl` run) |
| Missing verification | **No recorded manual walkthrough of the website by a person.** Browser runs are not in CI, and their logs and screenshots are not committed |

## Coverage assessment

| Area | Auto-J | Auto-N | Auto-B | Manual (recorded) | Assessment |
|---|---|---|---|---|---|
| TC-01 Registration | ✔ | ✔ | ✔ | — | Strong; the server-side password and e-mail rules are a documented limitation |
| TC-02 Login / logout | ✔ | ✔ | ✔ | — | Strong |
| TC-03 Auth / expiry | ✔ | ✔ | ✔ | — | Good, but **real time-based expiry is untested** |
| TC-04 Menu / filter | ✔ | ✔ | ✔ | — | Strong |
| TC-05 Add to cart | ✔ | ✔ | ✔ | — | Strong |
| TC-06 Quantities | ✔ | ✔ | ✔ | — | Strong; the 99 limit is not checked in a browser |
| TC-07 Remove / clear | ✔ | ✔ | ✔ | — | Strong |
| TC-08 Checkout eligibility | ✔ | ✔ | ✔ | — | Strong |
| TC-09 Successful payment | ✔ | ✔ | ✔ | — | Strong |
| TC-10 Confirmation / receipt | ✔ | ✔ | ✔ | — | Strong; the historical-price change is verified at service level only |
| TC-11 Decline / retry | ✔ | ✔ | ✔ | — | Strong |
| TC-12 Unknown outcome | ✔ | ✔ | ✔ | — | Strong |
| TC-13 Recovery / idempotency | ✔ | ✔ | ✔ | — | Strong (including concurrency) |
| TC-14 History / dashboard | ✔ | ✔ | ✔ | — | Strong; the five-order limit is not checked in a browser |
| TC-15 Data isolation | ✔ | — | ✔ | — | Strong |
| TC-16 Staff restrictions | ✔ | ✔ | ✔ | — | Strong |
| TC-17 Persistence | ✔ | — | partial | E4 (API) | **No browser-level restart test** |
| TC-18 Invalid input / errors | ✔ | ✔ | ✔ (simulated failures) | — | Good |
| TC-19 Unavailable items | ✔ | ✔ | ✔ cart/checkout real; menu mocked | — | Good; the menu path could use the real backend |
| TC-20 Full journey | ✔ (API) | — | ✔ | E4 (API only) | Strong automation; **no recorded manual website run** |

**Cross-cutting gaps**

1. **No manual test execution of the website is recorded.** Deliverable 5 is likely to expect manual test records
   (tester, date, steps, actual result, pass/fail, evidence).
2. **Browser test evidence is not preserved.** It exists only as written results in the milestone notes; the raw
   logs and screenshots are not committed, and the browser suites do not run in CI.
3. **Real session expiry by elapsed time is untested** (TC-03).
4. **No browser-level application restart** (TC-17).
5. **Smaller gaps:** the 99-unit limit (TC-06) and the five-order dashboard limit (TC-14) have no browser check; the
   menu's unavailable states use mocks (TC-19).
6. **Single browser engine:** all browser tests use Chromium; Firefox and WebKit are not covered.
7. **The assignment's own requirement list is not available,** so traceability to the Deliverable 5 rubric is
   unconfirmed. *(Update, 8 Dec 2026: Jada Rivera executed parts of M-01 and M-03–M-06 manually in Safari on macOS; M-02 was not executed manually. One defect, DEF-M-01, was found. See [`test-evidence/manual-safari/`](test-evidence/manual-safari/README.md).)*
