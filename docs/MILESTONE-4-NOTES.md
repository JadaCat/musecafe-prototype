# Milestone 4 — Frontend–backend integration and system verification

Branch `phase-3-frontend`, starting from `dc7061e` (Milestone 3 F6, approved). This milestone verifies the finished
website and backend as one application. No features were added and no backend production code changed.

## How to run the verification

All browser tests run against the **packaged application** on a **throwaway database under `target/`**; the
development database (`./data`) is never used. Prerequisites: Java 21, Maven, Node.js 18+, and Playwright with
Chromium (resolvable by `require("playwright")`).

```bash
mvn clean test
```

```bash
node --test src/test/js/*.test.mjs
```

```bash
tools/run-browser-tests.sh
```

The script builds the jar and deletes and recreates `target/browser-tests/`. It starts the application there
(`AUTO_SERVER` H2 database, port 18080; override with `PORT=`), runs every suite, stops the application and exits
non-zero if any suite fails. Logs and screenshots go to `target/browser-tests/`. To run one suite:

```bash
tools/run-browser-tests.sh journey
```

| Suite | File | Covers |
|---|---|---|
| Full customer journey (new) | `src/test/browser/journey.e2e.mjs` | The 16-step journey below, cross-page consistency |
| Site audit (new) | `src/test/browser/site-audit.e2e.mjs` | Navigation and auth state, accessibility rules on every page, security, failures never shown as success |
| Login, registration, dashboard (F2) | `auth-dashboard.e2e.mjs` | Unchanged |
| Menu (F3) | `menu.e2e.mjs` | Unchanged |
| Cart (F4) | `cart.e2e.mjs` | Unchanged |
| Checkout and payment safety (F5) | `checkout.e2e.mjs` | Unchanged |
| Order history (F6) | `orders.e2e.mjs` | Unchanged |

## Results

| Check | Result |
|---|---|
| `mvn clean test` (Java 21) | 219 tests in 42 classes, 0 failures/errors/skips |
| `node --test src/test/js/*.test.mjs` | 140/140 |
| `journey.e2e.mjs` (desktop 1280×900, tablet 768×1024, iPhone 13) | 63/63, run 3 times |
| `site-audit.e2e.mjs` (same sizes) | 129/129, run 3 times |
| F2–F6 suites on the Milestone 4 build | 100/100, 131/131, 138/138, 123/123, 87/87 (579 checks) |
| All seven suites in one `tools/run-browser-tests.sh` run on a fresh database | 771/771 |
| Development database | `data/musecafedb.mv.db` checksum and timestamp unchanged |

### 1. Full customer journey

Everything goes through the UI, at each size, on the real backend; the API is read only to compare.

1. **The site opens:** the landing page, with three live menu items.
2. **Register:** the hero's account button opens the registration form; the new account is signed in.
3. **Sign in:** sign out, then sign in with the form.
4. **Dashboard:** greeting, e-mail, empty cart, no orders.
5. **Menu:** opened from the header; filtered to Bakery.
6. **Three items added:** one from Bakery, two from another category.
7. **Quantities changed:** + on one line, typing 3 on another; the server confirms 2, 3 and 6 units.
8. **Cart total:** the server's subtotal, which equals the sum of the line totals (e.g. $20.75 = $7.50 + $9.00 +
   $4.25), and "6 items".
9. **Checkout:** exactly the cart's items, quantities, prices and totals.
10. **Approved payment:** the order is PAID / COMPLETED and its total equals the cart subtotal.
11. **Confirmation:** order number, receipt, items, quantities, prices and total, all equal to the server and to the
    cart.
12. **Order history:** opened from the header; the same number, total, Paid / Completed and receipt.
13. **The order reopened:** same items, total and receipt, and no payment form.
14. **Dashboard:** the recent order is the same order (number, total, Paid, receipt), and the cart is empty.
15. **Sign out:** the session is cleared and the old token gets 401 from the server.
16. **Signed in again from the order-history link:** the order is still listed unchanged, with the same receipt
    on its page.

Throughout: no horizontal overflow, the token never appears in a URL or the console, nothing goes into
`localStorage`, and there are no JavaScript errors.

**Cross-page consistency:** the order number, items, quantities, unit prices, line totals, total, order status,
payment status and receipt number were identical on the checkout, confirmation, reopened order, order history and
dashboard pages, and equal to `GET /api/orders/{id}`.

### 2. Cross-page navigation and authentication state (site audit)

* **Signed out:**
  * the header shows *Menu* and *Sign in*;
  * every landing and footer link resolves (200);
  * each protected page (dashboard, cart, checkout, order history, order) redirects to
    `/login.html?next=<that page>`.
* **Signed in:**
  * *Menu*, *Dashboard*, *Orders* and *Cart* each navigate correctly and set `aria-current="page"`;
  * the landing hero offers *Go to your dashboard*;
  * visiting the login page forwards to the dashboard.

### 3. Payment safety

Rechecked by the F5 suite on this build (123/123) against the real backend:

* successful payment;
* declined payment followed by an explicit retry on the same order (one payment request, no second checkout, no
  new order);
* unknown outcome: pending, no automatic or offered retry, and "Check status again" sends no POST;
* duplicate submission: one request;
* a lost answer after the server placed the order: recovery with the same `Idempotency-Key` returns the same order,
  with no duplicate;
* a refresh while the request is running: exactly one order;
* an expired session at *Place order*: login, then recovery once.

Reopening a paid order shows its receipt and no payment form (journey step 13). The frontend never retries an unknown
payment on its own, and recovery never creates a second order.

### 4. Security and error handling (site audit)

* **Protected pages** require authentication and return to the requested page after signing in.
* **Another customer's orders:**
  * the page says "Order not found" and shows none of the order;
  * `GET /api/orders/{id}` and `POST /api/orders/{id}/payment` answer 404;
  * that customer's own history is empty.
* **A real staff account:** a registered account whose role was changed to `BARISTA` in the throwaway database.
  * Every customer page (dashboard, cart, checkout, order history, order) shows an explanation without a retry.
  * The menu can be browsed, but adding to a cart says "Only customer accounts…".
  * `GET /api/cart`, `POST /api/cart/items`, `POST /api/checkout`, `GET /api/orders`, `GET /api/orders/{id}` and
    `GET /api/dashboard` all answer 403.
* **Tokens:** never in a URL or console output; `localStorage` stays empty.
* **Card data:** no page has a card field (`autocomplete="cc-*"`); `StaticFrontendTest` also checks every page and
  script.
* **Failed requests never report success:**
  * a failed add to cart shows an error, not "added";
  * a failed cart update leaves the quantity unchanged;
  * a failed checkout offers recovery instead of a confirmation;
  * a failed payment retry keeps the declined page.

### 5. Responsiveness and accessibility (site audit)

On every page, at all three sizes, signed out, signed in with an empty account, and signed in with paid, declined
and pending orders, a cart and a malformed order link (19 page states × 3 sizes):

* `lang="en"`;
* exactly one `h1`, the first heading, and no skipped heading levels;
* every link and button has an accessible name; every field has a label;
* no duplicate ids;
* every target is at least 24×24 px (WCAG 2.2 AA 2.5.8);
* `<header>`, `<nav>`, `<main>` and `<footer>` are present;
* **every Tab stop has a visible focus indicator;**
* no horizontal overflow.

The earlier suites cover keyboard operation, focus management and live-region announcements page by page.

## Defects found and corrected

Found by an exploratory audit of every page at three sizes (the same rules now run in `site-audit.e2e.mjs`), and by
reviewing the staff-account paths.

| # | Defect | Fix |
|---|---|---|
| 1 | **Heading levels skipped (`h1` → `h3`)** on the empty cart, blocked checkout, empty order history and order error pages: the shared empty and error states always used `h3` | `emptyState` and `errorState` take a heading `level` (default 2); inside an existing `h2` section (dashboard recent orders, landing menu preview, style guide) they use 3 |
| 2 | **The login page's first heading was an `h2`** (the decorative "Order ahead, skip the queue" above the form's `h1`) | It is now a styled paragraph (`.auth__intro-title` keeps the look) |
| 3 | **The style guide had two `h1`s** (a typography sample) | The samples use new `.as-h1`…`.as-h4` heading styles without being headings |
| 4 | **`/order.html?id=<not a UUID>` showed "We couldn't load your order" with a useless *Try again*** (the server answers 400 for a malformed id) | The page accepts only UUID-shaped ids and treats a 400 as "Order not found" |
| 5 | **Staff accounts on checkout and on an order page saw "Something went wrong on our side"** (the dashboard, cart and history already explained the 403) | Both pages now explain that they are for customer accounts, with no retry |
| 6 | **The landing hero always said "Sign in or create an account"**, even when signed in (the header already reflected the state) | When signed in it reads "Go to your dashboard" and links there |

No backend defects were found.

## Remaining risks and limitations

* **The browser tests are not in CI:** CI has no browser, and installing Playwright there would add tooling.
  `tools/run-browser-tests.sh` makes them one command locally. CI runs the Java and Node suites.
* **Automated accessibility rules are not a full audit.** Colour contrast is checked at the design-token level
  (Milestone 3 F1/F3), not per rendered element, and no screen-reader software was used. Announcements were
  verified through live-region contents.
* **Staff accounts are made by changing a role in the throwaway database:** the website has no staff management, by
  design.
* **Pending (`tok_error`) payments stay pending:** resolution is staff-only and has no HTTP endpoint (documented
  since Milestone 2).
* **Sessions are in memory:** they end on a server restart (customers simply sign in again; the website handles the
  401).
* **The checkout attempt is per browser tab** (`sessionStorage`), as documented in F5.
