# Muse Café — Frontend Architecture (Milestone 3)

The customer website is plain **HTML5, CSS3 and vanilla JavaScript (ES modules)**, served by the Spring Boot
application itself from `src/main/resources/static/`. There is no framework, no bundler and no npm dependency: what
is in the repository is exactly what the browser loads. API details: [`API-REFERENCE.md`](API-REFERENCE.md);
integration rules: [`FRONTEND-INTEGRATION.md`](FRONTEND-INTEGRATION.md).

## Decision: one HTML page per screen

| Screen | URL | Access | Phase |
|---|---|---|---|
| Landing page | `/` (`index.html`) | public | F1 (done) |
| Login / registration | `/login.html?next=…` | public | F2 |
| Dashboard | `/dashboard.html` | signed in | F2 |
| Menu | `/menu.html` | public | F3 |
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
├── login.html  dashboard.html  menu.html  cart.html  checkout.html  order.html  orders.html
│                              Screen pages: real shell + auth guard, content placeholder until F2–F4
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
    ├── layout.js              Shared shell, the app-wide `api`/`client` instances, auth guard, 401 handling
    ├── ui/dom.js              h() element builder (text only, never innerHTML), icons
    ├── ui/components.js       button, withBusy, orderStatusBadge, paymentStatusBadge, notice, toast,
    │                          loading, skeletonCards, emptyState, errorState
    └── pages/                 One module per page: home.js, styleguide.js, placeholder.js (F2–F4 add the rest)

src/test/js/                   Node unit tests (node --test): api.test.mjs, format-session.test.mjs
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
`/login.html?next=<this page>` and returns `false`, so the page renders nothing. The navigation shows Dashboard,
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
  session and `layout.js` sends the user to `/login.html?next=…&expired=1` (or, on a public page, shows a toast and
  re-renders the header signed out). A 401 from the login form itself is just an error to show.
* **Endpoint helpers** (`createEndpoints`) cover every customer-journey route: `register`, `login`, `logout`, `me`,
  `dashboard`, `menu`, `cart`, `addToCart`, `setCartQuantity`, `removeFromCart`, `clearCart`,
  `checkout(cardToken, idempotencyKey)`, `pay`, `order`, `orders`. A route change is a one-line edit.
* **Money** stays a string end to end; `formatMoney("4.50")` → `$4.50` without floating point.
* **Times** have no zone; `formatDateTime` shows them as written (café-local time).

Security notes: API data is only ever rendered as text (`h()` / `textContent`), never as HTML. Post-login redirects
accept only same-site paths (`safeNext`). The token is kept in `sessionStorage` (cleared when the tab closes), as
`FRONTEND-INTEGRATION.md` recommends; no cookies.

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
| API client, formatting, session store | `node --test src/test/js/*.test.mjs`: 24 tests, no dependencies (Node 18+) |
| Served by Spring Boot; links resolve; API unaffected | `StaticFrontendTest` in `mvn clean test` |
| Responsive layout, console errors, auth flow | Manual or Playwright at 375 / 768 / 1280px (results in `MILESTONE-3-NOTES.md`) |

CI runs both the Node tests and `mvn clean test`.

To view the site locally, run the application (see the README) and open `http://localhost:8080/`.
