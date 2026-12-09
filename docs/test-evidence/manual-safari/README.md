# Student-executed manual testing in Safari (macOS)

CEN 4021 Deliverable 5, Muse Café. Individual project: Jada Rivera.

This folder records the **manual testing performed by Jada Rivera** on her own MacBook Air in Safari on
8 December 2026. It is separate from, and does not replace, the automated results: the 20 functional test cases
(TC-01–TC-20, executed 24-11-2026), the automated supplementary scenarios (run #52) and the final automated
verification (run #56) are unchanged. Manual results are not counted as additional test cases.

Results below are limited to what the 31 screenshots show. A step without screenshot evidence is recorded as
**not verified**, even if it may have been performed.

## Test environment

| Item | Value | Evidence |
|---|---|---|
| Tester | Jada Rivera (student, project author) | – |
| Date and time | 8 December 2026, 22:50–23:31 (Eastern Time), from the screenshot times | `00-Evidence-Index.txt` (original file names) |
| Computer | MacBook Air (M2, 2022), 8 GB memory | `08` (serial number redacted) |
| Operating system | macOS 27.2.1 "Golden Gate" | `08` |
| Browser | Safari 27.2 (22625.2.8.11.9) | `09` |
| Java | Java 21 (Homebrew OpenJDK), found automatically by the launcher | `07` |
| Application | Demonstration package `musecafe-demo-mac` from GitHub Actions run #56 (final `main`, `62d64c0`), started with the double-click launcher | `01`, `07` |
| Database | New demonstration database created by the launcher (**Start fresh**), separate from the development database | `07` |

Browser windows in screenshots 10–31 are cropped to the page, so the browser is not visible in them; they continue
the Safari session shown in 04–06. Screenshot 03 is **Chrome**, the Mac's default browser, which the launcher opened
automatically; testing continued in Safari.

## Results

| ID | Scenario | Related test cases | Result | Steps verified |
|---|---|---|---|---|
| MT-00 | Start the prototype on macOS with the launcher | (setup) | **Pass** | 6 / 6 |
| M-01 | Registration and login | TC-01, TC-02 | **Partially executed: verified steps passed** | 4 of 6 (steps 1 and 6 not verified) |
| M-02 | Session expiration | TC-03 | **Not executed** | 0 of 4 |
| M-03 | Successful checkout | TC-08, TC-09, TC-10 | **Partially executed: verified steps passed** | 5 of 6 (step 1 not verified) |
| M-04 | Declined payment and retry | TC-11 | **Pass** | 3 / 3 |
| M-05 | Unknown payment outcome | TC-12 | **Pass** | 4 / 4 |
| M-06 | Complete customer journey | TC-20 | **Partially executed: core journey passed** | 3 of 8 (steps 1, 4, 6); 2 and 3 partly |
| Visual review | Appearance, readability, navigation in Safari | site-wide | **One defect found** (DEF-M-01, since fixed and verified) | – |
| DEF-M-01 re-test | Menu button at narrow widths after the fix (9 Dec 2026) | – | **Pass** | 5 / 5 |

No verified step failed. One new defect was found by visual inspection; it was fixed and re-tested (below).

### MT-00 Start the prototype on macOS (Pass)

| Step | Observed | Evidence | Result |
|---|---|---|---|
| Package contents | `MuseCafe-Demo` folder with `musecafe-prototype.jar`, `READ-ME-FIRST.txt`, `Start-MuseCafe-Demo.command` | `01` | Pass |
| First start | macOS blocked the launcher: "Apple could not verify … is free of malware" (Move to Trash / Done), as described in the guide; it was then allowed in Privacy & Security | `02` | Pass (expected prompt) |
| Java | Launcher found Java 21 (Homebrew OpenJDK) without help | `07` | Pass |
| Start | "Mode: fresh (new demonstration database)"; "Muse Café is running at http://localhost:8080/" | `07` | Pass |
| Browser | The launcher opened the default browser (Chrome) automatically | `03` | Pass (observation: not Safari) |
| Safari | Home page at `localhost`: hero, simulated-payment sentence, feature cards, three menu items, four steps, footer "Muse Café · Academic Prototype" | `04`–`06` | Pass |

This is the first run of the launcher on real macOS hardware. Earlier it had been tested only on GitHub's Linux
runner and with simulated macOS commands.

### M-01 Registration and login (partially executed)

| Step | Expected | Observed | Evidence | Result |
|---|---|---|---|---|
| 1 Empty form | An error on each required field | No screenshot | – | **Not verified** |
| 2 Register | Signed in automatically | Account "Avery Tester" (`avery.safari@example.com`) created; signed in and returned to the home page ("Hello, Avery Tester", "Go to your dashboard"), the same return-to-page behaviour recorded for the automated run; dashboard "Welcome back, Avery", empty cart, "No orders yet" | `10`, `11`, `12` | Pass |
| 3 Sign out | "You have signed out of Muse Café." | Notice "Signed out – You have signed out of Muse Café." | `13` | Pass |
| 4 Wrong password | Error; password box emptied | "We couldn't sign you in – That e-mail and password don't match an account. Check them and try again."; e-mail kept, password box empty | `14` | Pass |
| 5 Correct password | Dashboard, "Hello, Avery Tester" | Dashboard with the header greeting | `15` | Pass |
| 6 Duplicate e-mail | "An account with this e-mail already exists" | No screenshot | – | **Not verified** |

### M-02 Session expiration (not executed)

No screenshots show the 31-minute idle wait or the "Your session has ended" notice. TC-03 remains verified by
automated tests only (lifecycle suite; supplementary scenario M-02 in run #52).

### M-03 Successful checkout (partially executed)

| Step | Expected | Observed | Evidence | Result |
|---|---|---|---|---|
| 1 Empty cart | Checkout disabled with a reason | Dashboard shows "Your cart is empty"; the cart page itself was not captured | `12` | **Not verified** |
| 2 Two items | Both listed; subtotal = line totals | Butter Croissant $3.50 + Cappuccino $4.50 = subtotal $8.00, "2 items" | `16`, `17` | Pass |
| 3 Change quantity, checkout | Totals update; checkout matches | "+" on Cappuccino: "Cart updated – Cappuccino quantity updated to 2. Your cart now has 3 items."; $9.00 line, subtotal $12.50; checkout lists the same items, total $12.50, "Taxes and fees: None" | `18`, `19` | Pass |
| 4 Payment section | Three simulated options; no card field | "Payments are simulated. No card details are needed and no real money is charged."; Approved / Declined / Unknown payment outcome; no card field | `19` | Pass |
| 5 Place order | Confirmation with number, receipt, items, total | "Thank you, your order is confirmed"; `MC-ORD-20261208-4D4E9641`; Paid / Completed; receipt `MC-20261208-895E5A2E`; $12.50; notice that café collection and staff preparation aren't part of the prototype | `20` | Pass |
| 6 Orders | Same order, Paid / Completed | 1 order: same number, $12.50, Paid, Completed, same receipt | `21` | Pass |

### M-04 Declined payment and retry (Pass)

| Step | Expected | Observed | Evidence | Result |
|---|---|---|---|---|
| 1 Declined | "Your payment was declined"; order saved; retry form | Espresso $3.00, order `MC-ORD-20261208-8E2C5393`: "Payment declined – Your order is saved and nothing was charged…"; status Awaiting payment; payment Declined; note "Declined (simulated)"; receipt "Issued once the order is paid"; "Try the payment again" form | `22` | Pass |
| 2 Retry approved | Same order confirmed with a receipt | Approved payment selected → "Thank you, your order is confirmed", same order number, Paid / Completed, receipt `MC-20261208-CD545E56` | `23`, `24` | Pass |
| 3 Orders | Only one order for this purchase | 2 orders in total: `8E2C5393` ($3.00, Paid) and `4D4E9641` ($12.50); no duplicate | `25` | Pass |

### M-05 Unknown payment outcome (Pass)

| Step | Expected | Observed | Evidence | Result |
|---|---|---|---|---|
| 1 Unknown outcome | Waiting message; don't pay twice; staff not available | Cold Brew $4.25 → order `MC-ORD-20261208-3DE98EED`: "We're waiting to hear about your payment"; "…you should not pay twice… resolved by Muse Café staff, which isn't available through the website yet" | `26`, `27`, `28` | Pass |
| 2 No second payment | No payment form or retry | Only "Check status again" ("Checking only reads the order. It never starts another payment.") | `28` | Pass |
| 3 Check status | Still pending | "Status checked – This is the latest status from Muse Café."; Payment pending / Pending | `29` | Pass |
| 4 Orders | "Payment pending", "Please don't pay again" | 3 orders; `3DE98EED`: Payment pending, Pending, receipt "Not issued", "We're waiting to hear whether the payment went through. Please don't pay again." | `30` | Pass |

### M-06 Complete customer journey (partially executed)

The scenarios above together form one complete journey on a fresh database, in Safari:
home page → registration → dashboard → menu → cart → checkout → simulated payment → confirmation → order history →
dashboard. Screenshot `31` shows the final dashboard: empty cart and all three orders under Recent orders with
matching totals, statuses and receipts.

| Step | Observed | Result |
|---|---|---|
| 1 Register from the home page (fresh database) | `07`, `11`, `12` | Pass |
| 2 Menu filter by category | Menu with category filters and counts shown (`16`); filtering itself not captured | Not verified (filter) |
| 3 Typed quantity | Quantity changed with "+" (`18`), not typed | Not verified (typed entry) |
| 4 Checkout and approved payment | `19`, `20` | Pass |
| 5 View order from Orders | Not captured | Not verified |
| 6 Dashboard: recent orders, empty cart | `31` | Pass |
| 7 Sign out and in again, order kept | Sign-out/in was done before the orders (`13`–`15`), not after | Not verified |
| 8 Phone width | Not captured | Not verified |

## Defect DEF-M-01: menu button shown empty in Safari at narrow widths (fixed and verified)

| Field | Details |
|---|---|
| ID / severity | DEF-M-01 / **Medium** (usability; affects the only navigation control at narrow widths) |
| Found by | Jada Rivera, visual inspection in Safari 27.2 on macOS 27.2.1, 8 December 2026 |
| Evidence | `10-AUTH-Sign-In-Page.webp`: in a narrow Safari window the header shows the collapsed-menu button as an **empty circle**; the three-line menu icon is missing. In Chromium the same button shows the icon (supplementary screenshot `M-06-step-8-phone-order-history.jpg`). |
| Likely cause | The icon is an inline SVG (`static/js/ui/dom.js`, `icon()`) with no `width`/`height` attributes and no CSS size rule for `.icon`; Chromium gives it a size inside the flex button, Safari does not. Not confirmed in WebKit, because no WebKit browser is available to the automated tests. |
| Impact | Below 52rem (about 830 px) wide, e.g. phones and narrow windows, customers see a blank button and may not know where the menu is. The button's accessible name ("Open menu") is set. Wide windows are not affected. Whether the button still works in Safari was not tested. |
| Status | **Fixed and verified (9 December 2026).** Fix: commit `898fa2a`, one CSS rule giving `.icon` an explicit 1.25rem size (`css/components.css`). Automated: new suite `defm01` (24 checks, Chromium and WebKit) passed in run #61; with the fix overridden, WebKit drew the icon at 0 × 0, reproducing the defect. Manual: re-test in Safari by Jada Rivera, 5 / 5 steps passed (below). |
| Not caught by automation | All automated browser tests ran in Chromium only until the `defm01` suite added WebKit. |

## DEF-M-01 regression re-test in Safari (Pass)

Executed by Jada Rivera on 9 December 2026 (shortly after midnight, Eastern Time) on the same MacBook Air and
Safari 27.2, with the demonstration package `musecafe-demo-mac` from run #61 (commit `898fa2a`, which contains the
fix), started with **Start fresh** after the previous launcher was closed. Screenshots in `regression-defm01/`
(cropped to the page; re-encoded without metadata; no personal information visible).

| Step | Action | Expected | Observed | Evidence | Result |
|---|---|---|---|---|---|
| R-0 | Home page, wide window (baseline) | Normal header links | Header with Menu and Sign in links | `R-00` | Pass |
| R-1 | Sign-in page, narrow window | Button shows three lines | Round button with the three-line icon | `R-01` | Pass |
| R-2 | Click the button | Menu opens with Menu and Sign in; icon becomes X | Menu panel with "Menu" and "Sign in"; X icon | `R-02` | Pass |
| R-3 | Click the X | Menu closes; three lines back | Reported by the tester; no separate screenshot (the three-line icon is shown again in `R-04A`/`R-04B`) | – | Pass (reported) |
| R-4 | Home page and Menu page, narrow window | Three lines on both | Three-line icon on the Menu page and the home page; home page menu opens with X | `R-04A`, `R-04B` (2) | Pass |
| R-5 | Widen the window | Normal header links return | Menu page with the full header (Menu, Sign in) | `R-05` | Pass |

Result: **5 of 5 steps passed** (R-3 by the tester's report). DEF-M-01 is closed.

## Screenshots and privacy

The 31 screenshots of the first session are in `screenshots/` in their original order (WebP); the 7 re-test screenshots are in `regression-defm01/`. Before publishing:

* `08`: the Mac's **serial number** was covered.
* `07`: the account name, computer name and folder paths (title bar, login lines, "Folder:" and database path)
  were covered.
* `04`–`06`: the browser **profile name and other open tabs** were covered.
* `03`: menu-bar status icons were covered.
* All images were re-encoded, which removes embedded metadata. The originals are not committed.

The test account (`Avery Tester`, `avery.safari@example.com`) is fictitious test data.

| File | Shows |
|---|---|
| 01-SETUP-Demo-Package-Contents | Package contents in Finder |
| 02-SETUP-macOS-Security-Prompt | macOS first-run block of the launcher |
| 03-SETUP-Initial-Landing-Page | Home page opened automatically in Chrome |
| 04-SETUP-Landing-Page-Desktop | Home page in Safari |
| 05-SETUP-Landing-Features-and-Menu | Feature cards and menu preview |
| 06-SETUP-Landing-Ordering-Steps | Four steps and footer |
| 07-SETUP-Launcher-Status | Launcher running (redacted) |
| 08-ENV-MacBook-Specifications | Computer and macOS version (serial redacted) |
| 09-ENV-Safari-Version | Safari version |
| 10-AUTH-Sign-In-Page | Sign-in page, narrow window (DEF-M-01) |
| 11-AUTH-Signed-In-Landing | Signed in after registration |
| 12-AUTH-Initial-Dashboard | New account dashboard |
| 13-AUTH-Successful-Signout | Sign-out notice |
| 14-AUTH-Invalid-Login | Wrong password |
| 15-AUTH-Successful-Login | Signed in again |
| 16-MENU-Menu-Display | Menu with filters |
| 17-CART-Initial-Cart | Cart with two items |
| 18-CART-Quantity-Update | Quantity updated, $12.50 |
| 19-PAY-Approved-Checkout | Checkout, simulated payment |
| 20-PAY-Approved-Confirmation | Order confirmed |
| 21-ORD-First-Order-History | One order |
| 22-PAY-Declined-Payment | Declined payment |
| 23-PAY-Retry-Selection | Retry with approved payment |
| 24-PAY-Successful-Retry | Same order paid |
| 25-ORD-Two-Order-History | Two orders, no duplicate |
| 26-CART-Cold-Brew | Cart for the unknown-outcome test |
| 27-PAY-Unknown-Outcome-Selection | Unknown outcome selected |
| 28-PAY-Pending-Confirmation | Payment pending |
| 29-PAY-Pending-Status-Check | Status checked, still pending |
| 30-ORD-Final-Order-History | Three orders, pending note |
| 31-JOURNEY-Final-Dashboard | Final dashboard |

Original file names (macOS screenshot times) are listed in [`evidence-index.txt`](evidence-index.txt).
