# Muse Café — Prototype Demonstration Guide (CEN 4021 Deliverable 5, Section 5.2)

| | |
|---|---|
| System | Muse Café: Café and Creative Workspace Management System (customer website and back-end API) |
| Repository and branch | `JadaCat/musecafe-prototype`, branch `phase-3-frontend` |
| Baseline | Commit `850bc9f` (D1 approved): functional tests 20/20, browser 845/845, Java 219/219, JavaScript 140/140, GitHub Actions run #25 |
| Verified build | Commit `bfdc482`, GitHub Actions **run #33** (manual demonstration verification after correction P-5; source of the report's screenshots); earlier run #29 at `65be9ee`: see [section 9](#9-demonstration-verification-results). macOS demonstration package: runs #38 and #40 (`c40cc06`); the final package is built by the manual run on `main` after integration |
| Companion documents | [`DELIVERABLE-5-USER-JOURNEY.md`](DELIVERABLE-5-USER-JOURNEY.md) (5.1), [`DELIVERABLE-5-FUNCTIONAL-TESTING.md`](DELIVERABLE-5-FUNCTIONAL-TESTING.md) (5.3), [`API-REFERENCE.md`](API-REFERENCE.md) |

---

## 1. Demonstration objectives

The demonstration shows that the prototype meets Deliverable 5, Section 5.2:

1. **A working prototype** built from functional components (accounts, menu, cart, order, payment, dashboard),
   middleware (request routing, authentication and sessions, JDBC transactions, the simulated payment processor) and
   UI components (the customer website).
2. **At least one complete user journey from start to finish:** a new customer goes from the landing page to a
   paid order in their order history, through the real website and back end, with data stored in the H2 database.
3. **Trustworthy behaviour:** totals calculated by the server, persistence, and safe handling of payment failures.
   These are shown briefly in the narration, with optional live error scenarios kept separate.

## 2. Prototype scope

**Demonstrated (implemented and verified):** landing page · registration · sign in and sign out · customer dashboard ·
menu browsing and category filtering · add to cart · quantity changes and server-calculated totals · checkout ·
simulated payment (approved, declined, unknown outcome) · order confirmation with receipt · order history.

**Not part of the prototype (say so if asked; do not demonstrate):** in-café order pickup, staff screens and staff
order handling, creative-workspace booking, loyalty and inventory over HTTP, real card payments. The landing page
states the pickup, workspace and payment limits in its own text (presentation corrections P-3 to P-5). Full list:
[`DELIVERABLE-5-USER-JOURNEY.md` §9](DELIVERABLE-5-USER-JOURNEY.md#9-scope-limitations).

### Presentation corrections made for the demonstration (D2)

Customer-facing text only; no functional, JavaScript-logic or back-end changes (commits `c68e92d` and `bfdc482`).

| ID | Change | Files |
|---|---|---|
| P-1 | Footer on every page: "Prototype · Milestone 3 · Design system" → **"Muse Café · Academic Prototype"** (same styling) | `static/js/layout.js` |
| P-2 | Developer style-guide link removed from the footer; `/styleguide.html` itself is unchanged and still served | `static/js/layout.js` |
| P-3 | Landing and sign-in pages say payments are simulated and no card is charged; "pay securely" / "with your card" removed | `static/index.html`, `static/login.html` |
| P-4 | Workspace card: "Workspace booking isn't part of this online prototype." Collect step: "In-café pickup isn't part of this prototype." | `static/index.html` |
| P-5 (D3) | Remaining pickup wording removed: menu introduction ("Collecting orders in the café isn't part of this prototype"), paid-order notice ("Collecting orders in the café and staff preparation aren't part of this prototype"), sign-in headline ("Order ahead, keep every receipt") and two page descriptions. Commit `bfdc482` | `static/menu.html`, `static/js/order-model.js`, `static/login.html`, `static/index.html` |

## 3. Environment and startup instructions

### Recommended for the recording: the macOS launcher (no Terminal commands, no Maven)

The manual CI job packages the jar it has just tested together with a double-click launcher
([`tools/mac-demo/`](../tools/mac-demo/)) as the artifact **`musecafe-demo-mac`**, after starting that launcher with the tested jar
(fresh and resume, from a folder whose path contains spaces) on the CI runner. An optional second job
(input `mac_check`) does the same on a macOS runner when GitHub has macOS capacity. On the Mac: download the artifact from the
run page, open `MuseCafe-Demo.zip`, double-click `Start-MuseCafe-Demo.command`. It needs Java 21 only, keeps its
demonstration database in `MuseCafe-Demo/demo-database/` (never `./data`), offers **Start fresh** or **Resume**, and
opens `http://localhost:8080/` (or the next free port up to 8085). Close its Terminal window to stop. First-run macOS
prompts and the details are in `READ-ME-FIRST.txt`.

### From the project folder (developer procedure)

The demonstration uses its **own throwaway database** under `target/demo/`. The development database (`./data`)
is never opened. This is the throwaway-database procedure already in the [README](../README.md#run).

**Requirements:** Java 21 and Maven (as for development). macOS: make sure Java 21 is active first:

```bash
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"; export PATH="$JAVA_HOME/bin:$PATH"
```

| Step | Command (from the project folder) | Result |
|---|---|---|
| Build | `mvn -DskipTests package` | `target/musecafe-prototype-0.1.0-SNAPSHOT.jar` |
| Start on a clean demo database | `java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --spring.datasource.url=jdbc:h2:file:./target/demo/musecafe` | Log shows `Sample menu loaded`; the site is at `http://localhost:8080/` |
| Check it is up (optional) | `curl http://localhost:8080/health` | A JSON health response |
| Open the website | Browser: `http://localhost:8080/` | Muse Café landing page |
| Stop | `Ctrl+C` in the terminal running the application | Application stops; the demo data stays in `target/demo/` |
| Reset to a clean demo database | Stop the application, then `rm -rf target/demo` | Next start creates empty tables and loads the 13-item sample menu again |

`mvn clean` also deletes `target/demo/` (and the jar). The demo database, like everything under `target/`, is ignored
by Git and never committed.

**How this procedure was verified:** the same steps (package the jar, start it with `--spring.datasource.url` on a
new database under `target/`, use the site, stop it) ran in GitHub Actions run #29 through
`tools/run-browser-tests.sh` ([section 9](#9-demonstration-verification-results)). The exact commands above were not
run on the presenter's Mac.

## 4. Demonstration prerequisites

* [ ] Clean demo database (reset as above) and application started; the log shows `Sample menu loaded`.
* [ ] Browser window about 1440×900 (the size used for the verification screenshots), zoom 100%, no other tabs
  visible, bookmarks bar hidden.
* [ ] Opened at `http://localhost:8080/`, signed out.
* [ ] Demo account details ready to type (a new account is created live):
  first name **Avery**, last name **Demo**, e-mail **avery.demo@example.com**, password **Demo-Pass-2026**
  (at least 8 characters). Re-recording on the same database needs a reset or a new e-mail, because each e-mail
  can register only once.
* [ ] Demo order decided: **Butter Croissant** ($3.50, Bakery) and **Cappuccino** ($4.50, Coffee) ×2 = **$12.50**.
* [ ] Recording does not start until the landing page's menu preview has loaded (three items).

## 5. Timed customer journey walkthrough

Target: **about 6½ minutes** for the core demonstration (within the 5–7 minute plan). The times are a speaking plan,
not a measurement: the automated run of the same clicks took 3.9 s of machine time, which says nothing about
presenter time. Rehearse once with a timer.

| # | Time | Section | Page | Exact actions | What to say (key points) |
|---|---|---|---|---|---|
| 0 | 0:00–0:30 | Introduction | Landing (`/`) | Nothing; landing page on screen | Muse Café: café and creative workspace. The prototype covers the customer ordering journey end to end: Spring Boot back end, H2 database, plain-JavaScript website |
| 1 | 0:30–1:00 | Landing page and navigation | `/` | Point at the header (Muse Café logo, which links home; **Menu**; **Sign in**), the menu preview, the "How it works" steps | The menu preview is live data from `GET /api/menu`. The page states what the prototype does and doesn't include (simulated payment, no pickup step) |
| 2 | 1:00–1:45 | Registration | `/login.html` | Click **Sign in or create an account** → tab **Create account** → fill First name, Last name, E-mail, Password, Confirm password → click **Create account** | Validation happens in the browser first and again on the server. Passwords are stored only as a PBKDF2 hash. The new account is signed in |
| 3 | 1:45–2:05 | Authentication | Header → `/login.html` | Click **Sign out** (header) → on the **Sign in** tab enter the same e-mail and password → click **Sign in** | Sign-in issues a 30-minute session token; sign-out invalidates it on the server |
| 4 | 2:05–2:30 | Customer dashboard | `/dashboard.html` | Point at "Welcome back, Avery", the account card, the empty cart, "No orders yet" | The dashboard is one call (`GET /api/dashboard`) combining the account, the cart summary and the recent orders |
| 5 | 2:30–3:10 | Menu browsing and filtering | `/menu.html` | Click **Menu** (header) → click the **Bakery** filter | Four categories. Filtering updates the page and the URL without reloading; one item (Pumpkin Spice Latte) is unavailable and not listed |
| 6 | 3:10–3:35 | Adding products | `/menu.html` | **Add to cart** on **Butter Croissant** → click **All items** → **Add to cart** on **Cappuccino** | Each addition is confirmed by the server ("… was added to your cart. You now have 2 items.") |
| 7 | 3:35–4:10 | Quantities and totals | `/cart.html` | Click **View cart** in the confirmation → click **+** on Cappuccino (quantity 2) | The server recalculates the line totals and subtotal: 2 × $4.50 + $3.50 = **$12.50**, 3 items. Quantities are limited to 1–99 |
| 8 | 4:10–4:50 | Checkout and simulated payment | `/checkout.html` | Click **Go to checkout** → point at the items, the $12.50 total and the "Payments are simulated" notice → keep **Approved payment** selected → click **Place order** | No card details are ever collected; three demonstration options simulate approved, declined and unknown outcomes. Checkout sends an `Idempotency-Key`, so a repeated request can't create a second order |
| 9 | 4:50–5:20 | Confirmation and receipt | `/order.html?id=…` | Point at "Thank you, your order is confirmed", the order number (`MC-ORD-…`), receipt number (`MC-…`), status **Paid**, the items and the total | Prices are copied into the order when it's placed, so the receipt doesn't change if the menu does later |
| 10 | 5:20–5:45 | Order history | `/orders.html` | Click **Orders** (header) | The same order, total, **Paid / Completed** status and receipt, newest first |
| 11 | 5:45–6:15 | Data persistence (explanation) | `/orders.html` | Optional: **Sign out**, sign in again, the order is still there | Data is stored in H2 through JDBC with real transactions (commit and rollback). Orders, carts and accounts survive sign-out and application restarts; the automated tests restart the application to prove it (TC-17) |
| 12 | 6:15–6:45 | Error handling and payment safety (explanation) | Any | None, or run an optional scenario from section 7 if time allows | Declined payments keep the order and allow a retry on the same order; an unknown outcome is never retried automatically, so the customer can't pay twice; interrupted checkouts recover with the same key; every error has a message and a way forward |

## 6. Expected system responses

All of these were observed in the automated runs of this walkthrough (run #29; run #33 after correction P-5; section 9).

| # | Action | Expected response |
|---|---|---|
| 1 | Open `/` | Page title begins "Muse Café"; menu preview shows 3 items; footer reads "Muse Café · Academic Prototype" |
| 2 | **Create account** | Dashboard opens; header greeting "Hello, Avery Demo" |
| 3 | **Sign out** / **Sign in** | Sign-in page, then the dashboard again |
| 4 | Dashboard | "Welcome back, Avery"; account e-mail shown; empty cart; "No orders yet" |
| 5 | **Menu**, then **Bakery** | Categories Coffee, Tea & Other Drinks, Bakery, Light Bites; after the filter only Bakery is shown and the URL has `?category=` |
| 6 | **Add to cart** ×2 | Status message ends "Cappuccino was added to your cart. You now have 2 items." |
| 7 | **+** on Cappuccino | Cappuccino quantity 2; summary "3 items", subtotal **$12.50** |
| 8 | **Go to checkout** | Total $12.50; notice "Payments are simulated. No card details are needed and no real money is charged."; **Approved payment** preselected; no card-number field |
| 9 | **Place order** | "Thank you, your order is confirmed"; notice "Your payment was received and your order is recorded. Collecting orders in the café and staff preparation aren't part of this prototype."; order number and receipt number shown; status **Paid**; total $12.50 |
| 10 | **Orders** | The same order with total $12.50, status **Paid**, payment **Completed**, same receipt number |

## 7. Optional error-handling demonstrations

Run these **after** the main walkthrough, and only if time allows, so they can't interrupt it. Both were verified in
run #29 (checks N1 and N2).

| Scenario | Actions | Expected response | Test case |
|---|---|---|---|
| N1. Wrong password | **Sign out** → enter the demo e-mail with a wrong password → **Sign in** | Alert "We couldn't sign you in: That e-mail and password don't match an account. Check them and try again."; still signed out | TC-02, TC-18 |
| N2. Declined payment, then retry | Sign in → add any item (e.g. Espresso) → **View cart** → **Go to checkout** → choose **Declined payment** → **Place order** → on the order page keep **Approved payment** → **Try payment again** | First: "Payment declined", the order is saved and nothing was charged. After the retry: the **same** order (same page) is confirmed as Paid, with no second order | TC-11 |

Other behaviour that can be described but is best not shown live (each is covered by automated tests):
**Unknown payment outcome** (TC-12; the order stays pending and is never retried automatically),
**interrupted checkout recovery** (TC-13), **unavailable items** (TC-19), **another customer's order is hidden** (TC-15).

## 8. Troubleshooting and recovery

| Symptom | Cause | Recovery |
|---|---|---|
| `Web server failed to start. Port 8080 was already in use.` | Another application, or an earlier Muse Café, is running | Stop it, or start with `--server.port=8081` and open `http://localhost:8081/` |
| `Database may be already in use` | Two copies of the application on the same demo database | Stop the other copy (`Ctrl+C`), then start again |
| `UnsupportedClassVersionError` or build errors about the Java version | Java older than 21 is active | Run the `JAVA_HOME` line from section 3, then rebuild |
| Menu is empty or the sample menu is missing | The demo database was reused and changed, or sample data was disabled | Stop, `rm -rf target/demo`, start again; the log must show `Sample menu loaded` |
| "An account with this e-mail already exists" | The demo e-mail was registered in an earlier rehearsal on the same database | Reset the demo database, or register with another e-mail |
| Sent back to the sign-in page with "Your session has ended" | The 30-minute session expired, or the application was restarted (sessions are kept in memory) | Sign in again; the cart and orders are kept |
| Cart total differs from the plan | Extra items from a rehearsal | Use **Clear cart** on the cart page, or reset the database |
| A page shows an error with **Try again** | The application stopped or the network dropped | Check the terminal; restart if needed and click **Try again** |
| Anything unexpected mid-recording | — | Stop, reset the demo database (section 3), restart, record again from the landing page |

## 9. Demonstration verification results

**Method:** automated browser execution in GitHub Actions (Playwright 1.63.0, Chromium, headless, Ubuntu runner).
This is **automated browser testing, not a manual human test**. It ran through `tools/run-browser-tests.sh`, which
packages the jar, starts it on a throwaway database under `target/browser-tests/` and runs each suite against it.
The new suite [`src/test/browser/demo.e2e.mjs`](../src/test/browser/demo.e2e.mjs) performs the walkthrough above at
1440×900 and takes one screenshot per step.

**How to repeat it:** GitHub → **Actions** → **CI** → **Run workflow** (branch `phase-3-frontend`). The
`Demonstration verification (manual)` job runs only when started this way; pushes run only the existing Java and
JavaScript job, unchanged.

### Run #33 (current, after correction P-5)

[Run #33](https://github.com/JadaCat/musecafe-prototype/actions/runs/48148310556), commit `bfdc482`,
2026-12-08 19:58–20:04 UTC, conclusion **success**. Push run #32 on the same commit also passed (Java and JavaScript).

| Suite | Result |
|---|---|
| Java (`mvn -B clean test`) | **219/219** |
| JavaScript unit (`node --test`) | **140/140** |
| Browser, nine existing suites (journey 63, site-audit 129, auth-dashboard 100, menu 131, cart 138, checkout 123, orders 87, coverage-gaps 60, lifecycle 14) | **845/845**, unchanged |
| Browser, `demo` suite: the 26 checks below plus 11 P-5 checks | **37/37** |
| Development database | `OK: ./data was not created` (both jobs) |

The 11 new P-5 checks: on each of the 8 customer pages visited (9 visits), no text or page description promises
collection at the counter or "skip the queue"; the menu introduction states that collecting orders in the café isn't
part of this prototype; the paid-order notice states that collection and staff preparation aren't part of this
prototype. Example order from this run: `MC-ORD-20261208-56CAE056`, receipt `MC-20261208-DBA7E4AB`, $12.50.

Artifacts (kept until 2027-03-08): `demo-screenshots` (the 12 screenshots listed below, regenerated with the corrected
wording), `browser-test-results`, `surefire-reports`.

### Run #29 (D2 verification, kept for the record)

[Run #29](https://github.com/JadaCat/musecafe-prototype/actions/runs/48137270905), commit `65be9ee`,
2026-12-08 19:02–19:10 UTC, conclusion **success**.

| Suite | Result |
|---|---|
| Java (`mvn -B clean test`, job "mvn clean test (Java 21)") | **219/219** (0 failures, 0 errors, 0 skipped) |
| JavaScript unit (`node --test`) | **140/140** |
| Browser, nine existing suites: journey 63, site-audit 129, auth-dashboard 100, menu 131, cart 138, checkout 123, orders 87, coverage-gaps 60, lifecycle 14 | **845/845**, the same suites and counts as the Milestone 5 baseline |
| Browser, new `demo` suite: walkthrough D1–D10, presentation checks P-1 to P-4, optional scenarios N1–N2 | **26/26** |
| Development database | `OK: ./data was not created` (both jobs) |

Demo-suite checks recorded in the run log, all **PASS**:

| Check | Observed |
|---|---|
| D1 Landing: hero, navigation, 3-item live menu preview | PASS |
| P-3 Landing: simulated-payment wording; no "pay securely" / "with your card" | PASS: steps read "Check out with a simulated payment. No card details are needed." |
| P-4 Landing: workspace booking and in-café pickup stated as outside the prototype | PASS |
| P-3 Sign-in page: "Check out with a simulated payment (no card is charged)" | PASS |
| P-1/P-2 Footer "Muse Café · Academic Prototype", no developer link, no "Milestone", "Design system", F1–F6, TODO or Lorem text anywhere on the page | PASS on `/`, `/login.html`, `/dashboard.html`, `/menu.html`, `/cart.html`, `/checkout.html`, `/order.html`, `/orders.html` |
| D2 Registration → dashboard, "Hello, Avery Demo" | PASS |
| D3 Sign out, sign in → dashboard | PASS |
| D4 Dashboard: "Welcome back, Avery", e-mail, empty cart, no orders | PASS |
| D5 Menu: four categories; Bakery filter shows only Bakery | PASS |
| D6 Add Butter Croissant and Cappuccino: "You now have 2 items" | PASS |
| D7 Cart: Cappuccino ×2, "3 items", subtotal $12.50 | PASS |
| D8 Checkout: $12.50, simulated-payment notice, Approved payment preselected, no card field | PASS |
| D9 Confirmation: heading, order `MC-ORD-20261208-121C4F62`, receipt `MC-20261208-879C46B9`, Paid, $12.50 | PASS |
| D10 Order history: same order, $12.50, Paid / Completed, same receipt | PASS |
| No JavaScript errors or unexpected console errors | PASS |
| N1 Wrong password: "That e-mail and password don't match an account…", no session | PASS |
| N2 Declined payment: order kept, "nothing was charged", retry offered; retry pays the same order | PASS (2 checks) |

**Functional test cases:** TC-01 to TC-20 are covered by the Java, JavaScript and browser suites listed in
[`FUNCTIONAL-TEST-MATRIX.md`](FUNCTIONAL-TEST-MATRIX.md). All of those suites passed in run #29 with the baseline
counts, so the regression evidence for all 20 cases still holds. The Milestone 5 per-case results in
[`test-evidence/`](test-evidence/) are kept unchanged as the historical record.

### Artifacts of run #29 (retained by GitHub until 2027-03-08; superseded by run #33)

| Artifact | Contents |
|---|---|
| `demo-screenshots` | The 12 demonstration screenshots (1440×900, full page): `demo-01-landing`, `demo-02-registration-form`, `demo-03-dashboard`, `demo-04-menu-bakery-filter`, `demo-05-menu-added-to-cart`, `demo-06-cart-quantity-and-total`, `demo-07-checkout-simulated-payment`, `demo-08-order-confirmation`, `demo-09-order-history`, `demo-10-optional-wrong-password`, `demo-11-optional-declined-payment`, `demo-12-optional-retry-paid` |
| `browser-test-results` | Logs of all ten browser suites and every screenshot they took |
| `surefire-reports` | Per-class Java test reports |

**Visual review.** The run #29 screenshots were downloaded by the student and reviewed in Milestone 6 D3: branding and
the new footer were consistent and every image was readable, but two pieces of pickup wording were still visible
(menu introduction, confirmation notice; corrected as P-5) and `demo-12-optional-retry-paid` has a capture artifact
(the sticky header is drawn about 37 px too low over the order number), so it is not used in the report. The run #33
screenshots replace them; their review is recorded in the Deliverable 5 report.

### Earlier attempt (kept for the record)

[Run #27](https://github.com/JadaCat/musecafe-prototype/actions/runs/48136892783) (commit `55037f6`) **failed**
before any test ran. `tools/run-browser-tests.sh` looks up the H2 jar in `~/.m2` before it packages the application;
on a fresh CI runner that lookup found nothing and `set -e` ended the script without a message. Fix (commit
`65be9ee`): the CI job packages the jar in its own step first. The runner script and the tests were not changed by
the fix.

## 10. Known limitations

* **Prototype scope:** no in-café pickup, staff screens, workspace booking, loyalty or inventory over HTTP, or real
  card payments (section 2).
* **Simulated payments only:** three demonstration options; card numbers are refused (L-08). A payment with an
  unknown outcome can only be resolved by a staff service operation with no website (L-04).
* **Sessions are in memory:** they last 30 minutes and end when the application restarts (L-03). Data in the
  database is unaffected.
* **Verification environment:** the demonstration was verified by automated browser execution in Chromium on a
  GitHub-hosted Linux runner, not by a person and not on the presenter's Mac or in other browsers (L-02).
* **Timings are planned, not measured:** section 5 is a speaking plan to rehearse against.
* **Screenshots not yet visually reviewed** (section 9).
* The other documented limitations (L-01 to L-10) are listed in
  [`test-evidence/known-limitations.md`](test-evidence/known-limitations.md).
