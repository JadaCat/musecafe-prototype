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
| Cart | `/cart.html` | signed in | F3 |
| Checkout | `/checkout.html` | signed in | F4 |
| Order confirmation | `/order.html?id=<orderId>` | signed in | F4 |
| Order history | `/orders.html` | signed in | F4 |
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
├── cart.html  checkout.html  order.html  orders.html
│                              Screen pages: real shell + auth guard, content placeholder until F4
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
    ├── layout.js              Shared shell, the app-wide `api`/`client` instances, auth guard, 401 handling
    ├── ui/dom.js              h() element builder (text only, never innerHTML), icons
    ├── ui/components.js       button, withBusy, orderStatusBadge, paymentStatusBadge, notice, toast,
    │                          loading, skeletonCards, emptyState, errorState
    └── pages/                 One module per page: home.js, login.js, dashboard.js, menu.js, styleguide.js, placeholder.js

src/test/js/                   Node unit tests (node --test): api, format-session, redirect, auth, dashboard-model,
                               menu-model, cart-actions
src/test/browser/              Playwright browser tests run against a live app: auth-dashboard.e2e.mjs (F2,
                               desktop + mobile), menu.e2e.mjs (F3, desktop + tablet + mobile)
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
| API client, formatting, session, redirects, auth flows, dashboard model, menu model, add to cart | `node --test src/test/js/*.test.mjs`: 77 tests, no dependencies (Node 18+) |
| Served by Spring Boot; links resolve; forms and auth markers present; API unaffected | `StaticFrontendTest` in `mvn clean test` |
| Real-browser flows (login, registration, dashboard, sign-out, expiry, redirects), desktop + mobile | `src/test/browser/auth-dashboard.e2e.mjs` (Playwright), against a running app on a throwaway database |
| Menu, filters and add to cart in a real browser, desktop + tablet + mobile | `src/test/browser/menu.e2e.mjs` (Playwright), same set-up |

CI runs the Node tests and `mvn clean test`. The browser test needs Playwright and Chromium, which CI does not
install; run it locally:

```bash
java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --server.port=18080 --spring.datasource.url=jdbc:h2:file:./target/demo-f2/musecafe
```

```bash
BASE_URL=http://localhost:18080 node src/test/browser/auth-dashboard.e2e.mjs
```

```bash
BASE_URL=http://localhost:18080 node src/test/browser/menu.e2e.mjs
```

To view the site locally, run the application (see the README) and open `http://localhost:8080/`.
