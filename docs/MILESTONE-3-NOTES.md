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

## F2 — Customer authentication and dashboard

Starts from `26054cf` (F1, approved). Details: *Authentication* and *Dashboard* in
[`FRONTEND-ARCHITECTURE.md`](FRONTEND-ARCHITECTURE.md).

**Scope delivered.**

* `login.html`: sign-in and registration forms in accessible tabs; `#register` opens registration.
* Validation is done in the browser, and server errors are shown on the right field.
* Password visibility toggles.
* Busy state and duplicate-submit protection.
* Automatic sign-in after registration.
* Safe `next` redirect.
* Session-expired and signed-out notices.
* `dashboard.html`: account, cart (total quantity, subtotal, link) and up to five recent orders (number, date, total,
  status, receipt), each with loading, empty, error/retry and 403 states.
* Protected pages stay hidden until the session check passes.
* Sign-out goes to `/login.html?signedout=1`.

**Not in scope (by instruction).** Menu, cart, checkout, confirmation and history screens (F3–F4).

**API usage confirmed against the code, not guessed.**

* `POST /api/accounts` takes `email`, `password`, `firstName`, `lastName` and an optional `phoneNumber`.
* `POST /api/auth/login` returns `{token, accountId, roles, expiresAt}`.
* `GET /api/me` returns `displayName` and `customer`.
* `GET /api/dashboard` returns `account{name,email}`, `cart{itemCount,subtotal,allItemsOrderable}` and
  `recentOrders[{orderId,orderNumber,status,total,placedAt,receiptNumber}]`.
* `CartView`/`DashboardView` document that `itemCount` counts units across all lines.
* The server checks only that e-mail and password are non-blank, that names are present and that the e-mail is
  unused (compared lower-cased). The column limits are e-mail 320, names 255 and phone 50.
* The website's e-mail-format and 8-character password rules are therefore client-side only.

**Backend.** No Java production code, configuration or schema changed.

### Verification

| Check | Result |
|---|---|
| `mvn clean test` (Java 21) | 214 tests in 42 classes, 0 failures/errors/skips (212 after F1 + 2 in `StaticFrontendTest`) |
| `node --test src/test/js/*.test.mjs` | 55/55 (F1's 24 + redirect 6, auth 19, dashboard model 6) |
| Browser test `auth-dashboard.e2e.mjs`, Chromium, desktop 1280×900 and iPhone 13 emulation | 100/100 checks (50 per layout), against the packaged jar on a throwaway database |
| F1 pages after the F2 changes | Landing, menu placeholder, style guide, cart redirect at 375/768/1280px: no overflow, no errors, live preview loads |
| Development database | `data/musecafedb.mv.db` checksum and timestamp unchanged |

The browser test covers, at both sizes:

* **Redirect and guard:** a signed-out dashboard redirects to `/login.html?next=%2Fdashboard.html`; protected
  content is hidden while the page script hasn't run (checked with the script blocked).
* **Validation:** empty sign-in shows two field errors, focuses the first invalid field and announces a summary;
  editing a field clears its error; registration catches a bad e-mail, a short password and a mismatched
  confirmation.
* **Tabs and toggle:** tabs work with arrow keys; the password toggle shows and hides the password
  (`aria-pressed`).
* **Registration → dashboard:** registering with a phone number signs in automatically and shows "Welcome back,
  Fran", the name and e-mail, the empty-cart state and the no-orders state.
* **Real orders:** with one paid (`tok_visa`) and one declined (`tok_decline`) order plus 2 cart units, the
  dashboard shows "2 items" and the matching subtotal, both orders newest first with the right status badges, the
  receipt on the paid order and "Not issued yet" on the unpaid one.
* **Mocked states:** a 500 shows the error state and "Try again" recovers; a 403 shows the staff message; a delayed
  response shows the loading skeleton with `aria-busy` and a status message.
* **Sign-out:** shows a confirmation and clears `sessionStorage`; the old token gets 401 from `/api/me`; the
  dashboard asks for login again.
* **Duplicate e-mail:** registering the same e-mail in upper case is reported on the e-mail field.
* **Wrong password:** shows a clear error and empties the password field.
* **Double submit:** a double click plus Enter during a slow login sends exactly one request, with the button busy.
* **Signed-in visitor:** opening the login page forwards to the dashboard.
* **Expired session:** an invalid token leads to `/login.html?next=%2Fdashboard.html&expired=1`, which shows "Your
  session has ended" with the session cleared; signing in returns to the dashboard.
* **`next` handling:** login returns to an originally requested `/orders.html`; `next` set to
  `https://evil.example/`, `//evil.example`, `/\evil.example` or `javascript:alert(1)` all land on
  `/dashboard.html`.
* **Hygiene:** the token never appears in a request URL, the page URL or the console; there are no JavaScript errors
  (the only console errors are Chromium's own logs of the deliberate 400/401/403/500 responses); no horizontal
  overflow.

### Issues found and fixed during F2

1. **The browser test's console check failed** because it treated Chromium's network log of the deliberate 400
   (duplicate e-mail) as an error. Fixed by tightening the check: no JavaScript errors at all, and no console errors
   other than the network log for the expected statuses. This was not an application defect.
2. **"Not issued yet" was set in the monospace receipt font**, which made it read like a code. It is now muted body
   text.

### Known limitations (not blocking)

* Sessions are checked by the server, not by the browser clock: `expiresAt` has no time zone, so the website relies
  on the 401 at the next request. Placeholder pages make no API call, so on those an expired session is noticed only
  on the next real request. The F3–F4 screens will all make calls.
* A staff account can sign in, but the dashboard answers 403. The page explains this; there are no staff screens yet.
* The browser test is run locally against a live app; CI runs the Node and Java tests (it has no browser).

## F3 — Interactive café menu

Starts from `f248d8f` (F2, approved). Details: *Menu* in [`FRONTEND-ARCHITECTURE.md`](FRONTEND-ARCHITECTURE.md).

**Scope delivered.**

* `menu.html` (public): every item from `GET /api/menu`, grouped by category in API order, on responsive cards
  showing name, price and availability.
* Category filtering:
  * an accessible toolbar with *All items* plus one button per category, none hard-coded
  * arrow keys, Home and End to move; `aria-pressed` for the selection
  * the choice kept in the URL, and changes announced to screen readers
* Add to cart:
  * signed-out visitors go to the login page and return to the menu, on the same filter and item
  * `POST /api/cart/items` with a live-region notification and *View cart*
  * one request at a time per item
  * a 401, 403, 400, 404, 409, network failure or server error each has its own message
* Unavailable items are muted and explained; their buttons are disabled and they are never sent to the API.
* Loading, empty-menu, empty-category, network-error and server-error states, with *Try again* on the errors.

**Not in scope (by instruction).** The cart page, checkout and order confirmation (F4).

**API contract confirmed in the code.** `MenuController.listMenu` → `MenuService.listOrderableItems()` →
`MenuItemSummary(menuItemId, name, price, categoryName, orderable)`; the items are only those from
`MenuItemRepository.findOrderable()`. So:

* **there is no item description**: the sample data has descriptions, but the API does not return them;
* **no separate category list**: categories come from `categoryName`;
* **`orderable` is always `true` from the live endpoint.** The sample "Pumpkin Spice Latte" (unavailable) is never
  returned.

The page supports unavailable items fully: from `orderable: false`, and when adding fails with 409 or 404 because an
item went off the menu after the page loaded. Showing currently unavailable items from the live API would need the
backend to return them; that is a product decision, not an integration blocker, so the backend was not changed.

Adding to a cart line that already holds 99 is refused by the server with 400 "A cart line can hold at most 99 …",
which the page shows as sent.

**Backend.** No Java production code, configuration or schema changed.

### Verification

| Check | Result |
|---|---|
| `mvn clean test` (Java 21) | 215 tests in 42 classes, 0 failures/errors/skips (214 after F2 + 1 in `StaticFrontendTest`) |
| `node --test src/test/js/*.test.mjs` | 77/77 (F2's 55 + menu model 11, add to cart 11) |
| `menu.e2e.mjs`, Chromium, desktop 1280×900, tablet 768×1024, iPhone 13 | 131/131 checks, against the packaged jar on a throwaway database |
| `auth-dashboard.e2e.mjs` rerun on the F3 build | 100/100 |
| Development database | `data/musecafedb.mv.db` checksum and timestamp unchanged |

The menu browser test covers, at each size:

* **Public menu:** public access; all 12 live items, in 4 category sections in API order; filter labels match the
  API's categories; cards show name, `$`-price and "Available"; signed-out hint.
* **Filtering:**
  * shows only the chosen category, without reloading;
  * `aria-pressed` indicates the selection; the URL keeps `?category=`; the change is announced;
  * arrow keys, Home, End, Enter and Space work, with a visible focus ring and one filter in the Tab order;
  * a deep link opens filtered; an unknown category shows the empty-category state, and *Show all items*
    recovers.
* **Signed-out add:** goes to login with `next=/menu.html?category=…#item-<id>` and makes no API call; after
  signing in the customer is back on that URL, with the item highlighted and its button focused.
* **Signed-in add:**
  * the notice names the item and the cart size ("You now have 1 item"), with *View cart* → `/cart.html`;
  * the result is in a polite live region;
  * `GET /api/cart` confirms quantity 1.
* **Duplicate clicks:** repeated clicks during a slow request send exactly one request, with the button busy.
* **409 race:** the card turns unavailable with an explanation.
* **Unavailable items (mocked `orderable:false`):** shown clearly; the button is disabled and described by the
  explanation; no API call is made.
* **States:** loading indicator with `aria-busy`. A network failure and a server failure each show their own error
  state, and *Try again* recovers. An empty menu shows its empty state with no filters.
* **Layout and hygiene:** no horizontal overflow, signed out or in. On mobile the filter bar is one 69 px row, and
  keyboard focus scrolls the last filter into view. No JavaScript errors.

### Issues found and fixed during F3

1. **The mobile filter bar wrapped to three rows** and covered much of the screen under the sticky header. It is
   now one horizontally scrolling row on phones (found in the screenshots).
2. **That change briefly caused horizontal page overflow on mobile (715 px wide).** The visually hidden " items"
   text in each filter is absolutely positioned and escaped the scrolling row. Fixed with `position: relative` on
   the filter buttons, and the browser test now asserts one row and no overflow.
3. **A category label in each card footer repeated the section heading** and squeezed "Add to cart" onto two lines
   for long category names. The label was removed and buttons no longer wrap.
4. **The line-through on unavailable prices could read as a discount.** It was removed; the muted style, badge and
   note make the state clear.

### Known limitations (not blocking)

* The live menu never contains unavailable items (backend filter, see above). That path is tested with mocked
  responses and the real 409 behaviour.
* The API has no item descriptions or images, so the cards show name, price and availability only.
* The browser tests are run locally against a live app; CI runs the Node and Java tests.

## F4 — Shopping cart

Starts from `fcb7429` (F3, approved). Details: *Cart* in [`FRONTEND-ARCHITECTURE.md`](FRONTEND-ARCHITECTURE.md).

**Scope delivered.**

* `cart.html` (signed in): each line's name, unit price, quantity, line total and availability; the summary shows
  total quantity, the server subtotal, *Go to checkout* and *Continue shopping*.
* Quantity:
  * + and − buttons, and a typed number committed with Enter or by leaving the field;
  * 0 removes the line;
  * the 0–99 limit is enforced, with explanations; invalid input is never sent.
* *Remove* per line, and *Clear cart* after a modal confirmation.
* One request at a time. The screen updates only from the server's response.
* Unavailable lines are marked and explained. They can be lowered or removed but not raised, and they block checkout.
* Checkout is a link to `/checkout.html` only when it's allowed; otherwise a disabled button with the reason.
* Loading, empty, error (network or server) with retry, and feedback after every update, removal and clear.

**Not in scope (by instruction).** Payment, checkout processing, order confirmation and order history.

**API contract confirmed in the code (`CartView`, `CartServiceImpl`).**

* An unavailable line keeps a `lineTotal` but is left out of `subtotal`.
* `PUT /api/cart/items/{id}` accepts 0–99 (0 removes), returns 404 for an item not in the cart, and 409 only when
  *raising* an unavailable line (lowering is always allowed).
* Adding past 99 is a 400.
* `DELETE /api/cart` with no open cart returns the empty view.

**Backend.** No Java production code, configuration or schema changed.

### Verification

| Check | Result |
|---|---|
| `mvn clean test` (Java 21) | 216 tests in 42 classes, 0 failures/errors/skips (215 after F3 + 1 in `StaticFrontendTest`) |
| `node --test src/test/js/*.test.mjs` | 98/98 (F3's 77 + cart model 10, cart editing 11) |
| `cart.e2e.mjs`, Chromium, desktop 1280×900, tablet 768×1024, iPhone 13 | 138/138 checks, run 3 times on the final build, against the packaged jar on a throwaway database |
| `menu.e2e.mjs` and `auth-dashboard.e2e.mjs` on the F4 build | 131/131 and 100/100 |
| Development database | `data/musecafedb.mv.db` checksum and timestamp unchanged |

**Unavailable items were tested on the real backend.** The test marked Cold Brew unavailable directly in the
throwaway H2 database (`AUTO_SERVER` mode; the script refuses any database outside `target/`), then restored it. So
these behaviours are real, not mocked:

* the server excluded the line from the subtotal;
* raising it was impossible;
* lowering and removing it worked;
* `POST /api/checkout` was refused with 409 while it was in the cart.

The cart browser test covers, at each size:

* **Access and empty cart:** the login redirect; the empty-cart state; checkout disabled with "Your cart is empty"
  at $0.00.
* **Adding from the menu:** two items added on the menu, then *View cart*. Each line shows name, "$4.50 each",
  quantity 1, the server's line total and Available; the summary shows "2 items" and the server subtotal; checkout
  links to `/checkout.html`.
* **Accessible names:** every control has one.
* **Quantity changes:**
  * + by keyboard sends one PUT and keeps focus, and the change is announced;
  * typing 5 + Enter updates the server; the field has a visible focus ring;
  * "abc", "100" and "-1" are explained and never sent; Escape restores the value;
  * − lowers the quantity.
* **Busy state:** during a slow update, extra + and Remove clicks send nothing (one request, cart `aria-busy`,
  controls disabled).
* **Failures:** a failed update (500) leaves the quantity unchanged and says so. A 409 explains and reloads.
* **Removal:** *Remove* deletes on the server, announces it, updates the summary and keeps focus. Typing 0 removes
  the last item and shows the empty cart.
* **Clear cart:** the dialog opens with "removes all 3 items" and focus on "Keep my cart". Escape and "Keep my cart"
  cancel with no request; confirming sends `DELETE /api/cart` and the clear is announced.
* **Unavailable items (real backend):**
  * badge and note; + disabled;
  * the subtotal equals the server's, which excludes the line;
  * checkout is disabled with the reason naming Cold Brew; the server refuses checkout (409);
  * the line can still be lowered; after removing it, checkout is a link again.
* **Checkout navigation:** *Go to checkout* opens `/checkout.html`.
* **States:** loading indicator; server error state with *Try again*; offline state.
* **Hygiene:** no horizontal overflow; `localStorage` empty (only the session in `sessionStorage`); no JavaScript
  errors.

### Issues found and fixed during F4

1. **Typed quantities were silently truncated.** The field had `maxlength="2"`, so typing "100" became "10" and was
   sent. The cap was removed, and validation now explains the 0–99 limit (found by the browser test).
2. **A detached quantity field could commit twice.** After typing 0 removed a line, the old field's late `change`
   event sent a second PUT for the removed item. The server's 404 then replaced "was removed" with a "refreshed"
   warning. Commits now ignore detached fields and always use the line as the server last described it (found by
   the browser test).
3. **Focus could be lost on removal.** Controls are disabled while a request runs, which can drop focus. The page
   now remembers which control was used before going busy and restores focus to it or near it.
4. **An unavailable first line's tint showed past the list's rounded corners.** It is now clipped.
5. **The browser test checked a 409 reload before it had finished.** It now waits for it (a test-only fix).

### Known limitations (not blocking)

* Unavailable lines can only arise when the menu changes. Customers can't cause it, so the test sets it up in the
  throwaway database.
* The browser tests are run locally against a live app; CI runs the Node and Java tests.

## F5 — Checkout and order confirmation

Starts from `5abfac0` (F4, approved). Details: *Checkout and order confirmation* in
[`FRONTEND-ARCHITECTURE.md`](FRONTEND-ARCHITECTURE.md).

**Scope delivered.**

* `checkout.html`:
  * the server's items, quantities, unit prices, line totals, subtotal and total;
  * eligibility (empty or unavailable carts are explained, with a way back to the cart);
  * a labelled demonstration payment selector (`tok_visa`, `tok_decline`, `tok_error`, simulated, no card fields);
  * idempotent placement with duplicate-click protection and recovery of interrupted attempts.
* `order.html?id=`: confirmation (number, status, receipt, items at their historical prices, total), declined with an
  explicit retry on the same order, pending with a read-only status check and an explanation, unpaid; own orders
  only.

**Not in scope (by instruction).** Order history, real payments, staff payment resolution.

**Backend contracts confirmed in the code (`OrderServiceImpl`) before choosing the recovery design.**

* `checkout` looks up `(customer, Idempotency-Key)` first. A repeat returns the existing order and starts a payment
  only if the order has none ("committed, but payment never started"). It never retries declined or pending
  payments.
* The key is saved only with the order. A refused checkout (empty cart, unavailable items, bad token) rolls back.
* Concurrent duplicates give the same order, or 409 "… already in progress" / "… finished without success".
* `retryPayment` refuses paid orders and orders with an open (pending) payment (409).
* `canRetryPayment` = not paid and no pending payment.

So the website stores the attempt before sending, keeps it until the answer is definite, and recovers by resending
the identical request. No new backend behaviour was needed or added.

**Backend.** No Java production code, configuration or schema changed.

### Verification

| Check | Result |
|---|---|
| `mvn clean test` (Java 21) | 218 tests in 42 classes, 0 failures/errors/skips (216 after F4 + 2 in `StaticFrontendTest`) |
| `node --test src/test/js/*.test.mjs` | 130/130 (F4's 98 + checkout attempts 7, checkout and retry 18, order model 7) |
| `checkout.e2e.mjs`, Chromium, desktop 1280×900, tablet 768×1024, iPhone 13 | 123/123 checks, run 3 times, against the packaged jar on a throwaway database |
| `cart.e2e.mjs`, `menu.e2e.mjs`, `auth-dashboard.e2e.mjs` on the F5 build | 138/138, 131/131, 100/100 |
| Development database | `data/musecafedb.mv.db` checksum and timestamp unchanged |

The checkout browser test covers, at each size, against the real backend:

* **Access and empty cart:** sign-in is required; an empty cart shows an explanation and *Back to your cart*, with
  no place-order button.
* **Menu → Cart → Checkout → Confirmation:**
  * items added on the menu; a quantity raised in the cart;
  * checkout rows and totals equal `GET /api/cart`; the three labelled tokens, with `tok_visa` preselected; the
    simulated-payment note; no text or card fields;
  * one `POST /api/checkout` with `Idempotency-Key: checkout-<uuid>` and body `{"cardToken":"tok_visa"}`.
* **Confirmation:**
  * heading, order number, Paid badge and receipt equal `GET /api/orders/{id}`;
  * items at their historical prices and the total; the announcement in a polite live region;
  * attempt cleared, cart empty.
* **Duplicate clicks:** clicks plus Enter during a slow request send one request.
* **Declined (`tok_decline`, HTTP 200):** the declined page with its reason and no receipt. *Try payment again*
  (`tok_visa`) sends one `POST /api/orders/{id}/payment`, with no second checkout and no new order (the order count
  went up by one in total), and the order is PAID.
* **Unknown outcome (`tok_error`):** the pending explanation mentions staff resolution; no retry is offered;
  *Check status again* sends no POST and the order stays `PAYMENT_PENDING`.
* **Lost answer:** the request reached the server, which placed the order, and the browser lost the response. The
  page shows "couldn't confirm" and the recovery panel; *Finish my checkout* resent the same key and returned the
  same order (order count +1 only).
* **Refresh mid-request:** the server received the request and the page was refreshed before the answer. The same
  attempt was offered after the refresh; finishing created exactly one order with the same key.
* **Session expiry at *Place order*:** goes to `/login.html?next=%2Fcheckout.html&expired=1` with the attempt kept;
  after signing in, the recovery panel finished the checkout once.
* **Unavailable cart (H2):** an unavailable item blocks checkout, naming the item. If the item goes unavailable
  *while* the page is open, the server's 409 is explained, no order is created and the attempt is cleared.
* **Direct links:** a signed-out visit to an order goes to login and then back to the order. Another customer gets
  "Order not found" with no order data, and a malformed id gets the same.
* **Lost answer to a retry:** the order is reloaded and shown as paid (the server's truth).
* **Keyboard:** arrow keys change the payment choice, with a visible focus ring; Enter on *Place order* works.
* **Hygiene:** no horizontal overflow on checkout or order pages; no JavaScript errors.

### Issues found and fixed during F5

1. **The outcome message appeared twice** (the page notice and a visible live-region copy). The announcement is now
   screen-reader text when the message is already on screen.
2. **A heavy focus ring appeared around the heading** that the page focuses for screen readers. Headings and
   `<main>` focused only by script (`tabindex="-1"`) no longer draw the keyboard ring; real controls keep theirs.
3. **The phone layout hides the items-table header with absolute positioning,** the same trap as F3's page overflow.
   The table is now the positioning context (the overflow checks pass).
4. **Draft-code fixes before testing:**
   * the shared items table was moved out of a page module, so importing it doesn't start that page;
   * the payment badge was given the wrong field;
   * the "couldn't confirm" path re-rendered with an empty cart instead of reloading the real one.
5. **Browser-test fixes (not application defects).** Unregistering a route while its handler held a request
   released that request to the network, which turned the "refresh" scenario into a resend. Then, with
   `ignoreErrors`, the held handler kept capturing later requests. The test now releases the held request before
   unregistering.

### Known limitations (not blocking)

* **The attempt lives in `sessionStorage`,** which is per tab: it survives refreshes and navigation in that tab. A
  checkout interrupted in one tab is not offered for recovery in another tab, but resending from the original tab, or
  simply viewing the order, is always safe.
* **A pending (`tok_error`) payment stays pending:** resolution is staff-only and has no HTTP endpoint, as
  documented.
* **The browser tests run locally** against a live app; CI runs the Node and Java tests.

## F6 — Customer order history

Starts from `fb010ec` (F5, approved). Details: *Order history* in [`FRONTEND-ARCHITECTURE.md`](FRONTEND-ARCHITECTURE.md).

**Scope delivered.**

* `orders.html` (signed in): every order with its number, date placed, order status, payment status, total, receipt
  (when issued) and a *View order* link to the existing `/order.html?id=…`.
* Paid, declined, awaiting-payment and pending orders are clearly distinguished. A pending payment is never
  described as failed or retryable.
* Loading, empty (with *Browse the menu*), network and server errors with *Try again*, expired session and staff
  account states, all announced to screen readers.
* No second order-details implementation: payment retries, pending explanations, receipts and items stay on
  `order.html`.

**Backend contract confirmed in the code.**

* `GET /api/orders` → `OrderServiceImpl.listOrders(customerId)` → `JdbcOrderRepository.findByCustomer`, ordered by
  `CREATED_AT DESC, ID` (newest first).
* There is no paging or filtering. Each element is the full `OrderView`. Unpaid orders are reconciled with their
  payments when read.
* The customer comes only from the session (`CustomerIdentity.requireCustomerId`): 401 without a session, 403 for
  accounts without a customer profile (staff).
* The order status values are `AWAITING_PAYMENT`, `PAYMENT_PENDING` and `PAID`. Payment statuses are `PENDING`,
  `COMPLETED`, `FAILED` and the rest, and `payment` is null when nothing was attempted.

No new backend behaviour was needed.

**Backend.** No Java production code, configuration or schema changed.

### Verification

| Check | Result |
|---|---|
| `mvn clean test` (Java 21) | 219 tests in 42 classes, 0 failures/errors/skips (218 after F5 + 1 in `StaticFrontendTest`) |
| `node --test src/test/js/*.test.mjs` | 140/140 (F5's 130 + order history 10) |
| `orders.e2e.mjs`, Chromium, desktop 1280×900, tablet 768×1024, iPhone 13 | 87/87 checks, run twice, against the packaged jar on a throwaway database |
| `checkout`, `cart`, `menu`, `auth-dashboard` browser tests on the F6 build | 123/123, 138/138, 131/131, 100/100 |
| Development database | `data/musecafedb.mv.db` checksum and timestamp unchanged |

The order-history browser test (real orders placed through the API with `tok_visa`, `tok_decline` and `tok_error`)
covers, at each size:

* **Signed out and empty:** a signed-out visit goes to `/login.html?next=%2Forders.html`. With no orders, the empty
  state links to the menu, and the result is announced.
* **One paid order:** number, date, Paid / Completed, the server total and the receipt; "1 order".
* **Three orders:**
  * shown in the same newest-first order as `GET /api/orders`; every total equals the server's;
  * declined: Awaiting payment / Declined, with "Open the order to try the payment again";
  * pending: Payment pending / Pending, with "Please don't pay again" and no failure or retry wording;
  * receipts only on the paid order; each link is `/order.html?id=<id>`, named "View order <number>";
  * article headings; results announced; no overflow; nothing in `localStorage`; no customer id in the URL.
* **An order with no payment attempt (mocked; customers can't create one through the API):** "No payment yet" and
  "Open the order to pay".
* **Navigation:**
  * keyboard focus (visible ring) and Enter open the declined order on the existing page, with its retry form;
  * the pending order opens with its explanation and no retry;
  * the dashboard's *View all orders* opens the history.
* **States:** loading announced (`aria-busy`). Network and server failures each show their state, and *Try again*
  recovers. A staff account (mocked 403) gets an explanation with no retry.
* **Session expiry:** goes to login with `next` and `expired=1`, with the session cleared; signing in returns to the
  history.
* **Hygiene:** no JavaScript errors.

### Issues found during F6

None in the application. The new tests passed on their first full run, and the F2–F5 browser suites passed
unchanged.

### Known limitations (not blocking)

* **The API returns the whole history at once,** so a customer with a very long history gets one long page. Adding
  paging would need backend support.
* **There is no filtering by status or date,** because the endpoint doesn't support it.
* **`placedAt` has no time zone;** it is shown as the café-local time the server sent.
* **The browser tests run locally** against a live app; CI runs the Node and Java tests.
