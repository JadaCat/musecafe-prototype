# Muse Café — Frontend Architecture (Milestone 3)

The customer website is plain **HTML5, CSS3 and vanilla JavaScript (ES modules)**, served by the Spring Boot
application itself from `src/main/resources/static/`. There is no framework, no bundler and no npm dependency: what
is in the repository is exactly what the browser loads. API details: [`API-REFERENCE.md`](API-REFERENCE.md);
integration rules: [`FRONTEND-INTEGRATION.md`](FRONTEND-INTEGRATION.md).

## Decision: one HTML page per screen

| Screen | URL | Access | Phase |
|---|---|---|---|
| Landing page | `/` (`index.html`) | public | F1 (done) |
| Login / registration | `/login.html?next=…` (`#register` opens registration) | public | F2 (done) |
| Dashboard | `/dashboard.html` | signed in | F2 (done) |
| Menu | `/menu.html?category=<slug>` | public (adding to the cart needs a session) | F3 (done) |
| Cart | `/cart.html` | signed in | F4 (done) |
| Checkout | `/checkout.html` | signed in | F5 (done) |
| Order confirmation | `/order.html?id=<orderId>` | signed in (own orders only) | F5 (done) |
| Order history | `/orders.html` | signed in | F6 (done) |
| Design-system reference | `/styleguide.html` | public, not in the nav | F1 (done) |

Why multi-page rather than a single-page app with client-side routing:

* **Zero backend change.** Spring Boot serves existing files; a client route such as `/menu` would need a forwarding
  controller (see *Client-side routing* in `FRONTEND-INTEGRATION.md`). No Java code was changed for the website.
* **Deep links, refresh and the back button just work**, with no router to write or test.
* **Each screen is small and independent**: one HTML file plus one page module. Shared behaviour lives in shared
  modules, so nothing is duplicated between pages.
* Same origin as `/api`, so no CORS; bearer tokens, so no CSRF handling.

## Directory structure

```
src/main/resources/static/
├── index.html                 Landing page (hero, features, live menu preview, how it works)
├── login.html                 Sign-in and registration forms (tabs), F2
├── dashboard.html             Customer dashboard, F2
├── menu.html                  Café menu with category filters and add to cart, F3
├── cart.html                  Shopping cart: quantities, remove, clear (with confirmation), checkout eligibility, F4
├── checkout.html              Checkout: order review, demonstration payment, idempotent placement, recovery, F5
├── order.html                 Order confirmation: paid / declined (retry) / pending / unpaid, F5
├── orders.html                Order history: every order, newest first, linking to order.html, F6
├── styleguide.html            Palette, type and every component, for review
├── assets/logo.svg            Logo mark and favicon
├── css/
│   ├── main.css               Only stylesheet linked by pages: @imports the rest, plus utilities
│   ├── tokens.css             Design tokens (palette, roles, type, spacing, radii, shadows, motion)
│   ├── base.css               Reset and element defaults
│   ├── layout.css             Shell: skip link, header, responsive navigation, footer; stack/cluster/grid/split
│   ├── components.css         Buttons, form controls, cards, status badges, notices, toasts, loading, empty/error states
│   └── pages.css              Landing-page and style-guide specifics
└── js/
    ├── api.js                 Central API client + typed endpoint helpers (no browser globals: Node-testable)
    ├── session.js             Token storage (sessionStorage, memory fallback, never throws)
    ├── format.js              Money, date/time and status labels (pure functions)
    ├── redirect.js            safeNext / loginUrl: same-site post-login redirects only (pure)
    ├── auth.js                Form validation, sign-in and register-then-sign-in flows, messages (pure)
    ├── dashboard-model.js     GET /api/dashboard → display values (pure)
    ├── menu-model.js          GET /api/menu → categories, filter options, filtering (pure)
    ├── cart-actions.js        Add to cart: availability, sign-in redirect, duplicate-click guard, errors (pure)
    ├── cart-model.js          Cart view → lines and summary, quantity parsing, checkout eligibility, messages (pure)
    ├── cart-editor.js         Quantity, remove, clear via the cart API; one request at a time; errors (pure)
    ├── checkout-attempt.js    Idempotency keys; the unfinished checkout attempt in sessionStorage (pure, storage injected)
    ├── checkout.js            Demonstration tokens, order outcomes, checkout and payment-retry flows (pure)
    ├── order-model.js         Order → confirmation view model and outcome messages (pure)
    ├── orders-model.js        GET /api/orders → history rows, statuses and next steps (pure)
    ├── layout.js              Shared shell, the app-wide `api`/`client` instances, auth guard, 401 handling
    ├── ui/dom.js              h() element builder (text only, never innerHTML), icons
    ├── ui/components.js       button, withBusy, orderStatusBadge, paymentStatusBadge, notice, toast,
    │                          loading, skeletonCards, emptyState, errorState
    ├── ui/payment.js          Demonstration payment selector (radio cards; no card fields)
    ├── ui/items-table.js      Items table (stacks into labelled blocks on phones)
    └── pages/                 One module per page: home.js, login.js, dashboard.js, menu.js, cart.js, checkout.js,
                               order.js, orders.js, styleguide.js

src/test/js/                   Node unit tests (node --test): api, format-session, redirect, auth, dashboard-model,
                               menu-model, cart-actions, cart-model, cart-editor, checkout-attempt, checkout, order-model,
                               orders-model
src/test/browser/              Playwright browser tests run against a live app (tools/run-browser-tests.sh runs them all):
                               journey.e2e.mjs and site-audit.e2e.mjs (Milestone 4), auth-dashboard.e2e.mjs (F2,
                               desktop + mobile), menu.e2e.mjs (F3), cart.e2e.mjs (F4), checkout.e2e.mjs (F5) and orders.e2e.mjs (F6),
                               desktop + tablet + mobile
src/test/java/…/web/StaticFrontendTest.java
                               Spring Boot serves every page; every href/src/@import/import resolves; API still answers
```

## Page contract

Every page follows the same skeleton, so the shell is written once in `layout.js`:

```html
<body data-page="cart" data-auth="required">      <!-- data-auth only on signed-in pages -->
  <div id="site-header"></div>                     <!-- replaced by the shared header + navigation -->
  <main id="main" class="site-main" tabindex="-1">…</main>
  <div id="site-footer"></div>                     <!-- replaced by the shared footer -->
  <script type="module" src="/js/pages/cart.js">   <!-- in <head>; modules run after parsing -->
</body>
```

A page module calls `initLayout()` first. It adds the skip link, header (current page marked with
`aria-current="page"`), navigation and footer. On a `data-auth="required"` page without a session it redirects to
`/login.html?next=<this page>` and returns `false`, so the page renders nothing. Until the guard passes, the CSS rule
`body[data-auth="required"]:not([data-auth-checked]) .site-main { visibility: hidden }` keeps the page's content
hidden, so nothing flashes before a redirect; `initLayout()` sets `data-auth-checked` once a session is present. The navigation shows Dashboard,
Orders and Cart only when signed in, and Sign in / Sign out accordingly. Below 52rem (832px) the navigation collapses
behind a menu button (`aria-expanded`, closes on Escape).

## API client

All requests go through one client (`js/api.js`); pages never call `fetch` themselves.

```js
import { initLayout, api } from "../layout.js";

if (initLayout()) {
    const cart = await api.addToCart(menuItemId, 1);   // POST /api/cart/items, returns the cart view
}
```

* **Base path** `/api`, same origin. **JSON** in and out (`Accept`, `Content-Type`).
* **Authorization**: `Bearer <token>` from `session.js` on every request, except `register`, `login` and `menu`
  (`{auth: false}`).
* **Envelope**: resolves with `data`; any failure throws `ApiError { status, message }` carrying the backend's
  `error.message` (written for people: show it for 400/409). Status `0` means no usable response (network error or
  non-JSON body). Helpers: `isUnauthorized`, `isConflict`, `isValidation`, `isNetwork`, `isServer`, ….
* **401**: when a request that carried a token gets 401 (expired session, server restart), the client clears the
  session and `layout.js` sends the user to `/login.html?next=…&expired=1`, which shows "Your session has ended"
  (on a public page it shows a toast and re-renders the header signed out). A 401 from the login form itself is
  just an error to show.
* **Endpoint helpers** (`createEndpoints`) cover every customer-journey route: `register`, `login`, `logout`, `me`,
  `dashboard`, `menu`, `cart`, `addToCart`, `setCartQuantity`, `removeFromCart`, `clearCart`,
  `checkout(cardToken, idempotencyKey)`, `pay`, `order`, `orders`. A route change is a one-line edit.
* **Money** stays a string end to end; `formatMoney("4.50")` → `$4.50` without floating point.
* **Times** have no zone; `formatDateTime` shows them as written (café-local time).

Security notes: API data is only ever rendered as text (`h()` / `textContent`), never as HTML. Post-login redirects
accept only same-site paths (`safeNext`). The token is kept in `sessionStorage` (cleared when the tab closes), as
`FRONTEND-INTEGRATION.md` recommends; no cookies.

## Authentication (F2)

**Sign in** (`auth.signIn`): `POST /api/auth/login` → `session.save({token, accountId, roles, expiresAt})` →
`GET /api/me` → `session.update({displayName, customer})` → redirect. If `/me` fails, the session is cleared again
so the visitor is never half signed in. **Register** (`auth.registerAndSignIn`): `POST /api/accounts` with `email`,
`password`, `firstName`, `lastName` and, only when given, `phoneNumber`; then the same sign-in. If the account is
created but the automatic sign-in fails, the form switches to *Sign in* with the e-mail filled in.

**Redirect after sign-in**: `safeNext(?next=…)` (in `redirect.js`) accepts only same-site paths and otherwise
falls back to `/dashboard.html`. Rejected: absolute and protocol-relative URLs, backslash variants (`/\evil`),
`javascript:`/`data:` schemes, whitespace or control characters, and the login page itself. A signed-in visitor who
opens the login page is forwarded straight to the destination.

**Validation** (`auth.js`), shown per field (`aria-invalid`, message linked by `aria-describedby`) and in a
summary with links to each field; focus moves to the first invalid field:

| Form | Rules |
|---|---|
| Sign in | e-mail present and shaped like `name@example.com`; password present (no length rule, so older passwords still work) |
| Register | first and last name required (≤ 255); e-mail as above (≤ 320); phone optional, digits/spaces/`+-().`, ≤ 50; password 8–128 characters, not only spaces; confirmation must match |

The server itself only requires non-blank e-mail, password and names and an unused e-mail; the format and length
rules are the website's own. Server messages are shown as sent, except: a duplicate e-mail is attached to the
e-mail field with a hint to sign in; a failed sign-in (401) reads "That e-mail and password don't match an
account"; 5xx and network failures get a friendly retry message.

**Submitting**: the button shows a spinner and "Signing in…" / "Creating your account…" and is disabled; a second
click or Enter while a request runs is ignored, so at most one request is sent.

**Tokens** live only in `sessionStorage` (via `session.js`) and the `Authorization` header: never in a URL, query
string, fragment or log. **Sign out** calls `POST /api/auth/logout`, clears the session (even if the server is
unreachable) and opens `/login.html?signedout=1`.

## Dashboard (F2)

`GET /api/dashboard`, shaped by `dashboard-model.js`:

* **Heading** "Welcome back, <first name>".
* **Account** card: name and e-mail.
* **Cart** card: total quantity (`itemCount` is units across all lines: "2 items") and subtotal, with *View cart*;
  an empty cart says so and offers *Browse the menu*; a warning appears when some items are no longer orderable.
* **Recent orders**: up to five, newest first, each with order number (linking to `/order.html?id=…`), date, total,
  status badge (labelled by a "Status" term for screen readers) and receipt number, or "Not issued yet" while unpaid.
  None yet → an empty state with *Browse the menu*.
* **States**: skeleton loading with a screen-reader status; error state with *Try again*; 403 (a staff account)
  explains that the dashboard is for customers; 401 goes to the login page with the session-expired notice.

## Menu (F3)

**Data.** `GET /api/menu` (public) returns `[{menuItemId, name, price, categoryName, orderable}]`, already ordered
by category display order, category name, then item name. There is no description field and no separate category
list, so `menu-model.js` derives the categories from `categoryName` in the order they first appear. An item without a
category is grouped under "Other". Prices are formatted from the two-decimal string. **The endpoint returns only
orderable items** (`MenuServiceImpl.listOrderableItems`), so every item from the live API is available; the page
still honours `orderable: false` and marks an item unavailable when the cart API says so (409/404).

**Layout.** Each category is a section (`<h2>` plus item count) with a responsive grid of cards: name, price, an
"Available" / "Unavailable" badge and an *Add to cart* button. An unavailable card is muted, explains "Currently
unavailable. Check back soon.", and its button is disabled and labelled *Unavailable*. Signed-out visitors see a
hint to sign in or create an account; browsing needs no account.

**Filtering.** A toolbar (`role="toolbar"`, labelled "Filter the menu by category") offers *All items* plus one
toggle button per category, with item counts. Nothing is hard-coded: the buttons come from the data.
* The selected button has `aria-pressed="true"` and the espresso fill.
* The arrow keys, Home and End move between buttons (roving `tabindex`); Enter or Space selects; Tab leaves the
  toolbar.
* The page updates without reloading. The URL keeps the choice (`?category=bakery`, via `history.replaceState`) so
  it survives a refresh and the sign-in round trip.
* A visually hidden `role="status"` line announces "Showing 3 items in Bakery."
* An unknown category in the URL shows "Nothing in this category right now" with *Show all items*.
* On phones the toolbar is one horizontally scrolling row, sticky under the header; on wider screens it wraps.

**Add to cart** (`cart-actions.js`, wired in `pages/menu.js`):

| Situation | What happens |
|---|---|
| Unavailable item | Never sent to the API (the button is disabled; the action refuses it too) |
| Signed out | Redirect to `/login.html?next=/menu.html?category=…#item-<menuItemId>`; after signing in the customer is back on the menu with the same filter, and the item is highlighted with its button focused. Nothing is added automatically. |
| Signed in | `POST /api/cart/items {menuItemId, quantity: 1}`; the button shows "Adding…" (busy, disabled), then "Added ✓". A notice "<item> was added to your cart. You now have N items." appears with *View cart* (`/cart.html`). |
| Repeated clicks while a request runs | Ignored: one request per item at a time (different items can be added at once) |
| 401 (session expired) | Back to login with the same return destination and `expired=1` |
| 409 / 404 | The card turns unavailable in place: "has just become unavailable" / "is no longer on the menu" |
| 403 (staff account) | "Only customer accounts can add items to a cart." |
| 400 (e.g. a line already holds 99) | The server's message |
| Network / 5xx | "We couldn't reach Muse Café, so nothing was added…" / "Something went wrong, so <item> wasn't added…" |

Results appear in one persistent `aria-live="polite"` region under the filters, so screen readers announce every
outcome (the notice inside carries no second live role).

**States.** The loading state is a spinner with "Loading the menu…" plus skeleton cards (`aria-busy`). An empty menu
shows "The menu is being written", with no filters. A network failure shows "We couldn't reach Muse Café"; a server
failure shows "The menu isn't available right now". Both offer *Try again*.

## Cart (F4)

**Data.** Every cart endpoint returns the whole cart view:

```
{cartId|null, items: [{menuItemId, name, categoryName, unitPrice, quantity, lineTotal, orderable}],
 itemCount, subtotal, allItemsOrderable}
```

* `itemCount` counts units.
* `subtotal` counts orderable lines only. An unavailable line still carries a `lineTotal` at the current price.
* `cartId` is null until the first item is added.

**The server is the only state.** The page renders the server's cart, sends one change, and re-renders from the
response: nothing on screen changes until the server confirms it, and a failed request leaves the cart as it was.
Money is formatted from the server's strings and never added up in the browser. Nothing is copied to
`localStorage`.

**Each line** shows the name, "$4.50 each", an Available / Unavailable badge, a quantity control
(− / number field / +), *Remove* and the line total.

**Quantity rules** (`cart-model.js`, `cart-editor.js`):

| Action | Request | Notes |
|---|---|---|
| + | `PUT /api/cart/items/{id}` `{quantity: n + 1}` | Disabled at 99 (`CartItem.MAX_QUANTITY`) and for unavailable lines |
| − | `PUT … {quantity: n − 1}` | From 1 it sends 0, which removes the line |
| Typed number, Enter or leaving the field | `PUT … {quantity}` | Whole numbers 0–99 only; anything else is explained under the line and never sent; Escape restores the confirmed value; the same value sends nothing |
| Remove | `DELETE /api/cart/items/{id}` | |
| Clear cart | `DELETE /api/cart` | After a modal `<dialog>` confirmation ("Keep my cart" is focused; Escape cancels) |

* **One request at a time** for the whole cart: while a change runs, every control is disabled (`aria-busy` on the
  cart) and further clicks are ignored. Each response is the full cart, so concurrent requests could let an older
  answer overwrite a newer one.
* **Errors:**
  * 404 (no longer in the cart) or 409 (raising an item that became unavailable): explain, then reload the cart.
  * 400: the server's message.
  * Network or 5xx: "…so your cart wasn't changed".
  * 401: back to the login page via `layout.js`.
* **Accessibility:**
  * every control has a name ("Increase quantity of Cappuccino", "Quantity of Cappuccino", "Remove Cappuccino from
    your cart");
  * results are announced through one polite live region;
  * focus stays on the control that was used, or moves to the next sensible place when its line disappears.

**Unavailable lines** have a tinted background, a red *Unavailable* badge and "No longer available, so it can't be
checked out. Remove it to continue." Their quantity can be lowered or the line removed, but not raised. A warning sits
above the list, and the summary notes that they are not in the subtotal.

**Checkout eligibility** (`checkoutEligibility`): *Go to checkout* is a link to `/checkout.html` only when the cart
has items and every line is orderable (`allItemsOrderable`). Otherwise it is a disabled button, and the reason sits
beneath it: "Your cart is empty. Add something from the menu to check out." or "Some items are no longer available:
Cold Brew. Remove it to check out." This matches the server, which refuses checkout of an empty cart and of a cart
with unavailable items (409). The summary also shows the item count, the server subtotal and *Continue shopping*.

**States:**

* **Loading:** spinner with "Loading your cart…" and skeletons.
* **Empty:** "Your cart is empty" with *Browse the menu*; the summary shows checkout disabled with the reason.
* **Errors:** "We couldn't reach Muse Café" for network failures and "We couldn't load your cart" for server
  failures, both with *Try again*.
* **Staff account (403):** an explanation.

## Checkout and order confirmation (F5)

**Checkout page.** It loads `GET /api/cart` and shows:

* each item, quantity, unit price and line total, from the server;
* the subtotal, "Taxes and fees: None" and the total. The server defines `total` = `subtotal`; the figure is shown,
  not calculated, and the final amount is the order's own;
* *Edit cart* and *Back to cart* links.

An empty cart or one with unavailable items gets an explanation instead of the payment form (the same eligibility as
the cart page). The server makes the final check: a 409 at placement (an item went unavailable meanwhile) is
explained, and the page reloads.

**Demonstration payment** (`ui/payment.js`): three labelled radio cards, `tok_visa` (Approved payment),
`tok_decline` (Declined payment) and `tok_error` (Unknown payment outcome), under "Payments are simulated. No card
details are needed and no real money is charged." There is no card-number field anywhere, and `StaticFrontendTest`
fails if one appears. Only these three tokens are ever sent.

**Placing the order:** `POST /api/checkout`, header `Idempotency-Key`, body `{"cardToken": …}`. A declined or
pending payment still returns 200, so the outcome is read from the order in the body (`status`, `payment`,
`canRetryPayment`), never from the HTTP status. Every outcome then opens `/order.html?id=<orderId>&placed=1`, which
reads the order from the server.

**Idempotency and recovery** (`checkout-attempt.js`, `checkout.js`). This follows the backend's existing rules
(`OrderServiceImpl`): a key is recorded only with the order it creates; repeating it returns that order (even after
the cart was emptied) and starts a payment only if none was ever attempted; a refused checkout records nothing.

| When | What happens to the attempt `{key, cardToken, accountId}` in `sessionStorage` |
|---|---|
| *Place order* clicked, no unfinished attempt | A new key (`checkout-<uuid>`, `getRandomValues` fallback) is stored **before** the request is sent |
| An order comes back (paid, declined or pending) | Cleared: the outcome is known, and the next purchase gets a new key |
| 409 "cart is empty" / "no longer available", 400, 403 | Cleared: nothing was recorded |
| Network failure, timeout, 5xx, 409 "already in progress", 401, refresh or navigation mid-request | **Kept** |

While an attempt is kept, the checkout page shows **"Your last checkout didn't finish"** with *Finish my checkout*.
That resends the same request (same key, same token): it returns the order if one was placed, or places it exactly
once. A new key is never generated because a request timed out. Attempts belonging to another account are
discarded. A checkout request running is never doubled: the button is disabled and further clicks or Enter presses
are ignored.

**Order page** (`GET /api/orders/{id}`, own orders only; the server answers 404 for anyone else's):

| Outcome (from the server) | Shown |
|---|---|
| `PAID` | "Thank you, your order is confirmed"; receipt number, paid time |
| `AWAITING_PAYMENT`, last payment `FAILED`, `canRetryPayment` | "Your payment was declined": the order is kept, with the decline reason and a *Try payment again* form (`POST /api/orders/{id}/payment`, never a new order) |
| `AWAITING_PAYMENT`, no payment yet | "This order hasn't been paid yet": the same payment form |
| `PAYMENT_PENDING` | "We're waiting to hear about your payment": no retry, explains that staff resolution isn't available through the website yet; *Check status again* only re-reads the order |

**Every order shows:**

* order number, status badge, placed time, payment status and receipt (or "Issued once the order is paid");
* the items with the prices copied into the order at checkout, the subtotal and the server total.

**Retry outcomes:**

* A 409 (already paid, or pending) reloads the order.
* A lost answer to a retry reloads the order instead of assuming a result.

**Announcements:** outcomes are announced through a polite live region (screen-reader text when the same message
is already visible). Focus moves to the page heading.

**Direct links.** `/order.html?id=…` while signed out goes to the login page, then back to the order. A malformed or
foreign id shows "Order not found" without revealing anything.

## Order history (F6)

**Data.** `GET /api/orders` (`OrderController.listOrders` → `OrderServiceImpl.listOrders`):

* returns every order of the signed-in customer, newest first (`ORDER BY CREATED_AT DESC, ID`);
* has no paging or filtering;
* gives each order the same shape as `GET /api/orders/{id}`, with unpaid orders reconciled with their payments as
  they are read;
* takes the customer from the session only (there is no customer parameter): 401 without a session, 403 for a staff
  account.

The page keeps the server's order and calculates no money.

**Each order** (`orders-model.js`, rendered by `pages/orders.js`) is an `<article>` with the order number as its
heading and the item count. It then shows:

* placed time and total;
* an **order status** badge (Paid / Awaiting payment / Payment pending);
* a **payment** badge (Completed / Declined / Pending, or "No payment yet");
* the receipt number, or "Not issued";
* a *View order* link (`aria-label="View order <number>"`) to the existing `/order.html?id=…`. That page stays the
  only place for items, receipts, payment retries and the pending explanation.

A short note tells the customer what, if anything, to do. The outcome comes from `classifyOrder` (shared with F5):

| Outcome | Note |
|---|---|
| Paid | none |
| Declined (`AWAITING_PAYMENT`, last payment `FAILED`) | "The payment was declined. Open the order to try the payment again." |
| Awaiting payment, no attempt | "This order hasn't been paid yet. Open the order to pay for it." |
| Pending (`PAYMENT_PENDING`) | "We're waiting to hear whether the payment went through. Please don't pay again." (never called failed or retryable) |

**States:**

* Loading: spinner and skeletons with `aria-busy`.
* Empty: "No orders yet" with *Browse the menu*.
* Errors: network ("We couldn't reach Muse Café") and server ("We couldn't load your orders") failures, both with
  *Try again*.
* Staff account (403): an explanation with no retry.
* Expired session (401): login, then back to the history.
* Loading, results ("Showing 3 orders, newest first.") and errors are announced in a visually hidden polite live
  region.

Nothing is stored in the browser.

## Design system

The look: a specialty café crossed with a creative studio, with a minimalist, editorial feel and warm colours.

| Family | Tokens | Used for |
|---|---|---|
| Espresso | `--espresso-900 #241812` · `800 #33241b` · `700 #4a3428` · `500 #7a5d4b` | Text, primary buttons, footer |
| Cream | `--cream-50 #fffaf3` · `100 #f7f0e5` · `200 #efe4d3` · `300 #e2d3bd` | Page background, surfaces, borders |
| Sage | `--sage-100 #e6ebdf` · `300 #b7c3a8` · `500 #8a9a7b` · `700 #56644a` | Success, tags, calm accents |
| Terracotta | `--terracotta-100 #f6e2d9` · `500 #c0674a` · `700 #9a4a31` | Accent and call-to-action, links, errors |
| Caramel | `--caramel-100 #f6e8d2` · `400 #d6a25b` · `600 #a8742f` | Highlights, focus ring, warnings |

Components use **role tokens** (`--color-text`, `--color-primary`, `--color-accent`, `--color-success`, …) rather
than raw colours, so the palette can be retuned in one file. Every text/background pair used by components meets
WCAG AA (4.5:1). Measured: body text 15.3, muted text 6.4, links 5.5, status badges and notices 4.9–9.2, the accent
button 6.2, placeholder text 5.0.

* **Type**: headings in a book serif (Iowan Old Style / Palatino / Georgia), body in the system sans-serif. Both are
  system fonts, so the site makes no external requests. Fluid sizes via `clamp()`.
* **Spacing**: an 8-step scale (`--space-1` … `--space-8`). Content width is 72rem; reading width is 42rem.
* **Motion**: short (120–220ms) and subtle; switched off under `prefers-reduced-motion`.
* **Headings**: one `h1` per page and no skipped levels. The shared empty and error states take a `level` (2 under
  the page `h1`, 3 inside an `h2` section), and the `.as-h1`…`.as-h4` classes give the heading look to text that is
  not a heading.
* **Accessibility**:
  * skip link
  * visible caramel focus ring
  * 44px touch targets
  * landmarks and `aria-current`
  * live regions for loading and toasts
  * `role="alert"` for errors

**Order status indicators**:

| Status | Badge |
|---|---|
| `AWAITING_PAYMENT` | amber "Awaiting payment" |
| `PAYMENT_PENDING` | blue-grey "Payment pending", pulsing dot |
| `PAID` | sage "Paid" |
| Anything unknown | neutral, title-cased |

Payment statuses (`PENDING`, `COMPLETED`, `FAILED`, `VOIDED`, `PARTIALLY_REFUNDED`, `REFUNDED`) follow the same scheme.

## Testing

| What | How |
|---|---|
| API client, formatting, session, redirects, auth flows, dashboard model, menu model, add to cart, cart model and editing, checkout attempts, checkout and retry flows, order model, order history | `node --test src/test/js/*.test.mjs`: 140 tests, no dependencies (Node 18+) |
| Served by Spring Boot; links resolve; forms and auth markers present; API unaffected | `StaticFrontendTest` in `mvn clean test` |
| Real-browser flows (login, registration, dashboard, sign-out, expiry, redirects), desktop + mobile | `src/test/browser/auth-dashboard.e2e.mjs` (Playwright), against a running app on a throwaway database |
| Menu, filters and add to cart in a real browser, desktop + tablet + mobile | `src/test/browser/menu.e2e.mjs` (Playwright), same set-up |
| The complete customer journey with cross-page consistency (Milestone 4) | `src/test/browser/journey.e2e.mjs` |
| Whole-site audit: navigation and auth state, accessibility rules on every page, security, failures never shown as success (Milestone 4) | `src/test/browser/site-audit.e2e.mjs` (needs `H2_JAR` and `DB_URL`) |
| Coverage gaps: unavailable items on the real menu, the 99-unit limit, the dashboard's five-order limit, API validation observation (Milestone 5) | `src/test/browser/coverage-gaps.e2e.mjs` (needs `H2_JAR` and `DB_URL`) |
| Genuine session expiry and persistence across an application restart (Milestone 5) | `src/test/browser/lifecycle.e2e.mjs` (starts and stops its own jar on port 18081) |
| Order history with real paid, declined and pending orders; navigation; errors; session expiry | `src/test/browser/orders.e2e.mjs` (Playwright) |
| Checkout, payment outcomes, retry, recovery after lost answers and refreshes, session expiry, order confirmation | `src/test/browser/checkout.e2e.mjs` (Playwright); needs `H2_JAR` and `DB_URL` like the cart test |
| Cart in a real browser, desktop + tablet + mobile; unavailable items on the real backend | `src/test/browser/cart.e2e.mjs` (Playwright); with `H2_JAR` and `DB_URL` it marks an item unavailable in the throwaway database (start the app with `;AUTO_SERVER=TRUE`), otherwise it mocks that part |

CI runs the Node tests and `mvn clean test`. The browser tests need Playwright and Chromium, which CI does not
install. Run them all with `tools/run-browser-tests.sh` (Milestone 4), or one at a time against a running app:

```bash
java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --server.port=18080 --spring.datasource.url=jdbc:h2:file:./target/demo-f2/musecafe
```

```bash
BASE_URL=http://localhost:18080 node src/test/browser/auth-dashboard.e2e.mjs
```

```bash
BASE_URL=http://localhost:18080 node src/test/browser/menu.e2e.mjs
```

```bash
BASE_URL=http://localhost:18080 node src/test/browser/orders.e2e.mjs
```

```bash
BASE_URL=http://localhost:18080 H2_JAR=$HOME/.m2/repository/com/h2database/h2/2.2.224/h2-2.2.224.jar DB_URL="jdbc:h2:file:$PWD/target/demo-f2/musecafe;AUTO_SERVER=TRUE" node src/test/browser/cart.e2e.mjs
```

For the cart test, start the application with `"--spring.datasource.url=jdbc:h2:file:./target/demo-f2/musecafe;AUTO_SERVER=TRUE"`.
The script refuses a `DB_URL` outside `target/`.

To view the site locally, run the application (see the README) and open `http://localhost:8080/`.
