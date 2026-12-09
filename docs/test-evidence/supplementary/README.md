# Supplementary scenarios M-01 to M-06: execution results

Prepared by Jada Rivera (CEN 4021 Deliverable 5, individual project).

The six scenarios in [`../manual-test-checklist.md`](../manual-test-checklist.md) were originally written as manual
scripts. They were executed step by step by **automated browser execution** with Playwright in headless Chromium
(suite [`src/test/browser/supplementary.e2e.mjs`](../../../src/test/browser/supplementary.e2e.mjs)). This is not
manual testing by a person. The scenarios repeat behaviour already covered by TC-01 to TC-03, TC-08 to TC-12 and
TC-20, so they are **supplementary evidence, not additional functional test cases**: the functional test total stays 20.

| | |
|---|---|
| Run | GitHub Actions run #52 (manual demonstration verification), https://github.com/JadaCat/musecafe-prototype/actions/runs/48195944807 |
| Commit | `24a273d` (branch `phase-3-frontend`; application code identical to `main` at `c6f59ae`) |
| Date | 2026-12-09, 00:32–00:35 UTC (8 December 2026, Eastern Time) |
| Environment | Ubuntu runner, Chromium 153.0.8010.12 (Playwright 1.63.0, headless), Java 21 |
| Database | Throwaway H2 file database under `target/browser-tests-supplementary/` on port 18082; never `./data` |
| Result | **6 of 6 scenarios passed; 31 of 31 steps passed** (33/33 suite checks including set-up and console) |
| Artifact | `supplementary-scenarios` of run #52 (log and screenshots, kept by GitHub until 2027-03-09) |

The application was controlled as the scripts describe: started on a fresh database (Part A); restarted on the same
database with a short session for M-02; restarted with the normal session for M-03 to M-05; started on a fresh
database for M-06. **Deviation from the written script:** M-02 used a 20-second session and a 23-second wait instead
of 2 minutes and 2.5 minutes; the behaviour checked is the same.

## Summary

| Scenario | Related test cases | Steps passed | Result |
|---|---|---|---|
| M-01 Registration and login | TC-01, TC-02 | 6/6 | Pass |
| M-02 Session expiration | TC-03 | 4/4 | Pass |
| M-03 Successful checkout | TC-08, TC-09, TC-10 | 6/6 | Pass |
| M-04 Declined payment and retry | TC-11 | 3/3 | Pass |
| M-05 Unknown payment outcome | TC-12 | 4/4 | Pass |
| M-06 Complete customer journey | TC-20 | 8/8 | Pass |

## Discrepancy recorded

* **M-01 step 2 (script wording, not a defect).** The script expects the dashboard after registration. Because the
  scenario starts from the header's **Sign in** link on the home page, the application signs the customer in and
  returns to the page where Sign in was clicked (the home page), as designed and as tested in TC-03 (return to the
  requested page). The dashboard was then opened from the header and showed "Welcome back, Casey". The step passed
  on its purpose (automatic sign-in after registration); the script's expected-result wording is out of date.

No new defects were found. Expected HTTP errors seen (all caused by the scripted negative steps): 401 POST /api/auth/login during M-01 | 400 POST /api/accounts during M-01 | 401 GET /api/dashboard during M-02 | 401 GET /api/dashboard during M-02.

## Step results

| Step | Action | Input | Expected | Observed | Result |
|---|---|---|---|---|---|
| M-01.1 | Create account with every field empty | (all fields empty) | an error on each required field; focus on the first field; no account | 5 field errors; focus on register-first-name; still on /login.html?next=%2F | PASS |
| M-01.2 | Register with valid details | Casey Morgan, scenario-1796776366676@example.com, password coffee1234 | signed in automatically; "Welcome back, Casey" on the dashboard | signed in automatically ("Hello, Casey Morgan") and returned to /; dashboard shows "Welcome back, Casey" | PASS |
| M-01.3 | Sign out | - | "You have signed out of Muse Café." | notice shown | PASS |
| M-01.4 | Sign in with a wrong password | scenario-1796776366676@example.com / wrong-password | "That e-mail and password don't match an account…"; password box emptied | We couldn't sign you in  That e-mail and password don't match an account. Check them and try again.; password box empty | PASS |
| M-01.5 | Sign in with the correct password | scenario-1796776366676@example.com / coffee1234 | dashboard; header "Hello, Casey Morgan" | /dashboard.html, "Hello, Casey Morgan" | PASS |
| M-01.6 | Register the same e-mail again in capitals | SCENARIO-1796776366676@EXAMPLE.COM | "An account with this e-mail already exists…"; no second account | An account with this e-mail already exists. Sign in instead, or use another e-mail.; still on /login.html?signedout=1 | PASS |
| M-02.1 | After the restart, sign in and open Orders | scenario-1796776366676@example.com (account kept from M-01) | order history opens ("No orders yet") | /orders.html, "No orders yet" | PASS |
| M-02.2 | Leave the site untouched past the session lifetime | wait 23 s (session 20 s) | - | idle 23 s, no sign-out | PASS |
| M-02.3 | Click Dashboard | - | sign-in page with "Your session has ended" | /login.html?next=%2Fdashboard.html&expired=1; notice shown | PASS |
| M-02.4 | Sign in again | scenario-1796776366676@example.com / coffee1234 | returns to the requested page | /dashboard.html | PASS |
| M-03.1 | Open the empty cart | - | "Your cart is empty"; Go to checkout disabled with a reason | disabled true; reason "Your cart is empty. Add something from the menu to check out." | PASS |
| M-03.2 | Add two different items and open the cart | Espresso, Butter Croissant | both listed with prices; subtotal = sum of line totals | Espresso 1×$3.00 each=$3.00; Butter Croissant 1×$3.50 each=$3.50; subtotal $6.50 | PASS |
| M-03.3 | Press + on Espresso, then Go to checkout | Espresso quantity 1 → 2 | checkout lists the same items, quantities and total | Espresso ×2; Butter Croissant ×1; total $9.50 (cart $9.50) | PASS |
| M-03.4 | Look at the Payment section | - | three simulated options; no card-number field | payment-tok_visa, payment-tok_decline, payment-tok_error; "Payments are simulated" notice shown; card fields 0 | PASS |
| M-03.5 | Choose Approved payment and Place order once | Approved payment (tok_visa) | "Thank you, your order is confirmed" with order number, receipt, items and total | "Thank you, your order is confirmed"; MC-ORD-20261209-F5E9A018; receipt MC-20261209-9F73608D; 2 item lines; total $9.50 | PASS |
| M-03.6 | Open Orders | - | the same order as Paid / Completed with the same total and receipt | MC-ORD-20261209-F5E9A018 Paid / Completed, $9.50, MC-20261209-9F73608D | PASS |
| M-04.1 | Choose Declined payment and Place order | Cappuccino ×1, Declined payment (tok_decline) | "Your payment was declined"; order saved; receipt issued once paid; payment form shown | "Your payment was declined"; MC-ORD-20261209-A9EFDF19; receipt field "Issued once the order is paid"; retry form shown | PASS |
| M-04.2 | Choose Approved payment and Try payment again | Approved payment (tok_visa) | order confirmed with the same order number and a receipt | MC-ORD-20261209-A9EFDF19; receipt MC-20261209-27671873 | PASS |
| M-04.3 | Open Orders | - | only one order for this purchase, Paid | 1 row(s) for MC-ORD-20261209-A9EFDF19: Paid; 2 orders in total | PASS |
| M-05.1 | Choose Unknown payment outcome and Place order | Flat White ×1, Unknown payment outcome (tok_error) | "We're waiting to hear about your payment"; do not pay twice; staff resolution not available in this prototype | "We're waiting to hear about your payment"; Payment being confirmed  The payment processor hasn't told us whether your payment went through, so we won't try again automatically and you should not pay twice. In this prototype, pending payments are resolved by Muse Café staff, which isn't available through the website yet. You can check this order's status at any time. | PASS |
| M-05.2 | Look for a way to pay again | - | no payment form and no Try payment again | retry controls 0 | PASS |
| M-05.3 | Click Check status again | - | still shows the payment as pending | status "Payment pending" | PASS |
| M-05.4 | Open Orders | - | "Payment pending" with "Please don't pay again" | Payment pending; note "We're waiting to hear whether the payment went through. Please don't pay again." | PASS |
| M-06.1 | Register a new account from the home page | Jordan Lee, journey-1796776366676@example.com | dashboard greets; empty cart; "No orders yet" | "Welcome back, Jordan"; empty cart true; no orders true | PASS |
| M-06.2 | Filter by Bakery, then All items; add three items | Butter Croissant, Cappuccino, Avocado Toast | only Bakery, without reloading; then everything; each addition confirmed | filter → Bakery; all → 4 categories; page not reloaded true; last notice "Added to cartAvocado Toast was added to your cart. You now have 3 items.View cart" | PASS |
| M-06.3 | Type 3 in the Cappuccino quantity box and press Enter | 3 | quantity and totals update; change confirmed | Cappuccino 3 × $4.50 each = $13.50; "Cart updatedCappuccino quantity updated to 3. Your cart now has 5 items."; subtotal $25.50 | PASS |
| M-06.4 | Go to checkout, Approved payment, Place order | Approved payment (tok_visa) | order number, receipt number, items and total | MC-ORD-20261209-EFEF8387; receipt MC-20261209-182D2BB0; 3 items; total $25.50 | PASS |
| M-06.5 | Open Orders, then View order | - | the same order details and receipt | MC-ORD-20261209-EFEF8387; MC-20261209-182D2BB0; $25.50 | PASS |
| M-06.6 | Open Dashboard | - | the order under Recent orders; the cart is empty | recent MC-ORD-20261209-EFEF8387; cart empty true | PASS |
| M-06.7 | Sign out, sign in again, open Orders | journey-1796776366676@example.com / coffee1234 | the order is still there, unchanged | MC-ORD-20261209-EFEF8387 Paid, $25.50, MC-20261209-182D2BB0 | PASS |
| M-06.8 | Repeat steps 2–6 briefly at phone width | 390 × 844 viewport; Espresso, Approved payment | everything usable; no sideways scrolling | order MC-ORD-20261209-76B78C5A placed; horizontal overflow on no page | PASS |

## Screenshots

In `screenshots/` (JPEG, 1280 × 800; the M-06 step 8 image is at phone width, 390 × 844):

* `M-01-step-1-empty-form-errors.jpg`
* `M-01-step-4-wrong-password.jpg`
* `M-01-step-6-duplicate-email.jpg`
* `M-02-step-3-session-ended.jpg`
* `M-03-step-1-empty-cart.jpg`
* `M-03-step-4-payment-options.jpg`
* `M-03-step-5-confirmation.jpg`
* `M-03-step-6-order-history.jpg`
* `M-04-step-1-declined.jpg`
* `M-04-step-2-retry-confirmed.jpg`
* `M-05-step-1-pending.jpg`
* `M-05-step-4-orders-pending.jpg`
* `M-06-step-3-cart-typed-quantity.jpg`
* `M-06-step-5-view-order.jpg`
* `M-06-step-6-dashboard.jpg`
* `M-06-step-8-phone-order-history.jpg`

Full run record: [`run-52-supplementary.txt`](run-52-supplementary.txt) (the suite's log without the embedded image data).
