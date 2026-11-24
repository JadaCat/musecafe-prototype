# Muse Café — Frontend Integration (readiness after Milestone 2 P7)

How the planned customer website uses the backend, what is ready, and what to decide before building it.
Endpoint details: [`API-REFERENCE.md`](API-REFERENCE.md).

## Verdict

**Ready for the website, with no blocking gaps.** Every screen of the customer journey has the endpoints it
needs, the response formats are consistent (one envelope, string money, ISO times, UUID ids), and the whole journey
has been exercised end to end over real HTTP (see [`END-TO-END-TESTING.md`](END-TO-END-TESTING.md)). The items
under *Gaps* are improvements or decisions, not blockers.

## Deployment: same origin (no CORS)

Serve the website **from the Spring Boot application itself**, so pages and `/api` share one origin:

* Put the built static files (HTML, CSS, JS, images) under `src/main/resources/static/`. Spring Boot serves them
  with no configuration: verified, `GET /` returned a probe `index.html` as `text/html` while `/api/menu` answered
  from the same server.
* No CORS configuration is needed or present. Verified: a cross-origin preflight (`Origin: http://localhost:5173`)
  is refused with `403 Invalid CORS request`, so a separately hosted frontend **would** be blocked. Only add CORS if
  the website is deliberately deployed on another origin.
* Bearer tokens (not cookies) mean no CSRF protection is needed.
* For local front-end development with a separate dev server, prefer its built-in proxy for `/api` over enabling
  CORS in the backend.

**Client-side routing.** Spring Boot serves only files that exist: a client-side route such as `/menu` currently
returns Spring's default 404 JSON (verified). Either use one HTML page per screen (`/menu.html`, …), hash routing
(`/#/menu`), or add a small forwarding controller that returns `index.html` for non-`/api`, non-file paths when the
website framework is chosen. **Decided in Milestone 3 F1: one HTML page per screen** (no forwarding controller);
see [`FRONTEND-ARCHITECTURE.md`](FRONTEND-ARCHITECTURE.md).

## Screens and the endpoints behind them

| Screen | Calls | Uses from the response |
|---|---|---|
| **Register** | `POST /api/accounts` → then `POST /api/auth/login` | 201 `id`; 400 `error.message` (e.g. duplicate e-mail) |
| **Login** | `POST /api/auth/login` | `token` (keep in memory or `sessionStorage`), `roles`, `expiresAt`; 401 `Invalid email or password` |
| **Header / account menu** | `GET /api/me`; `POST /api/auth/logout` | `displayName`, `customer` |
| **Dashboard** | `GET /api/dashboard` | `account.name`, `account.email`; `cart.itemCount`, `cart.subtotal`, `cart.allItemsOrderable`; `recentOrders[]` (`orderNumber`, `status`, `total`, `placedAt`, `receiptNumber`) |
| **Menu** | `GET /api/menu` (public) | group by `categoryName` in the given order; `name`, `price`, `menuItemId` |
| **Cart** | `GET /api/cart`; `POST /api/cart/items`; `PUT` / `DELETE /api/cart/items/{menuItemId}`; `DELETE /api/cart` | every call returns the full cart view: re-render from the response; show `orderable:false` lines as "no longer available" with a remove button |
| **Checkout** | `POST /api/checkout` with a new `Idempotency-Key` per checkout attempt (e.g. a UUID created when the checkout page opens) and `cardToken` | branch on `status`: `PAID` → confirmation; `AWAITING_PAYMENT` + `canRetryPayment` → "card declined" and retry; `PAYMENT_PENDING` → "being confirmed" |
| **Payment retry** | `POST /api/orders/{orderId}/payment` | same order response |
| **Order confirmation** | `GET /api/orders/{orderId}` | `orderNumber`, `items[]`, `total`, `paidAt`, `payment.receiptNumber` |
| **Order history** | `GET /api/orders` | list, newest first |

### Client rules

* Send `Authorization: Bearer <token>` on every call except register, login and menu. On **any 401**, clear the
  token and go to the login screen (sessions expire after 30 minutes and on server restarts; there is no refresh).
* On a network error or timeout during checkout, **repeat the same request with the same `Idempotency-Key`**: it
  returns the same order and never charges twice. Use a new key only for a new purchase.
* Never send card numbers: the simulated processor accepts tokens only (`tok_visa`, `tok_decline`, `tok_error` for
  demonstrations). A card-number-looking value is rejected with 400.
* Display money strings as they are (`"4.50"`); do not parse them into binary floating-point numbers for arithmetic.
  The server computes every total.
* Times have no time zone (server local time); display them as local times.
* Show `error.message` to the user for 400 and 409; it is written for people.

## Gaps and decisions (none blocking)

| # | Item | Impact | Suggested handling |
|---|---|---|---|
| 1 | Menu items have no description, image or category id/display order (the frozen `MenuItemSummary` has name, price, category name, orderable) | The menu screen can show names, prices and categories only | Additive fields on the menu response if the design needs them |
| 2 | Client-side routes are not forwarded to `index.html` | Deep links to SPA routes 404 | Choose the routing style; add a forwarding controller if needed |
| 3 | Validation errors are one message, not per field | Forms show one message | Fine for the prototype; field-level errors would be additive |
| 4 | Registration does not sign in | Two calls on the register screen | Call login right after a 201 |
| 5 | Checkout answers 200 for a decline or a pending payment | The client must read `status` | Documented above |
| 6 | No "resolve pending payment" endpoint for staff | A `PAYMENT_PENDING` demo order stays pending | Staff tools are a later milestone |
| 7 | Times have no zone | Display only | Fine for one café location |
| 8 | Sessions are in memory | A server restart signs everyone out | Approved design; handle 401 |
| 9 | Profile edit and password change are implemented in `AccountController` but not routed | No account-settings screen yet | Map the existing actions when that screen is planned |
| 10 | Errors outside `/api` (e.g. a missing static file) use Spring's default JSON, not the envelope | Only affects non-API paths | Expected |

## Components behind each journey step

| Step | Endpoint(s) | Components |
|---|---|---|
| Login | `/api/accounts`, `/api/auth/*`, `/api/me` | `AccountController`, `AuthController` → `AccountService`, `AuthenticationManager`, `AccountCredentialVerifier`, `SessionManager` → `JdbcUserAccountRepository` |
| Dashboard | `/api/dashboard` | `DashboardController` → `DashboardService` → `AccountService`, `CartService`, `OrderService` |
| Menu | `/api/menu` | `MenuController` → `MenuServiceImpl` → `JdbcMenuCategoryRepository`, `JdbcMenuItemRepository` |
| Cart | `/api/cart…` | `CartController` → `CartServiceImpl` → `JdbcCartRepository`, `MenuService` |
| Checkout | `/api/checkout`, `/api/orders/{id}/payment` | `OrderController` → `OrderServiceImpl` → `CartService.checkOut`, `MenuService`, `PaymentServiceImpl` → `JdbcPaymentRepository`, `StubCardPaymentProcessor`; `JdbcOrderRepository` |
| Confirmation and history | `/api/orders…` | `OrderController` → `OrderServiceImpl` (reconciled with `PaymentService`) |
| Every request | — | `ApiGatewayController` → `ApiRoutes` / `ApiRequestMapper` → `RequestRouter` (request-boundary transaction cleanup) → `BaseController` (401/403 mapping), `CustomerIdentity`; `JdbcTransactionManager` / `TransactionalJdbcExecutor`; `MoneyJsonModule` |
