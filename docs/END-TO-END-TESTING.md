# Muse Café — End-to-End Testing (Milestone 2 P7)

## Automated end-to-end tests

Both classes start the **real application** (Spring Boot with Tomcat on a random port) and talk to it over HTTP with
Java's `HttpClient` (`e2e/ApiClient`), exactly as the website will. Only test set-up uses beans directly: creating
the menu (the customer journey has no menu administration, and development sample data is never loaded into tests)
and, for the 403 case, a staff account (created by an administrator).

### `e2e.CustomerJourneyEndToEndTest` (in-memory test database)

**`completeCustomerJourneyOverHttp`** — one continuous workflow:

| # | Step | Request(s) | Checked |
|---|---|---|---|
| 1 | Registration | `POST /api/accounts` | 201 with the account id |
| 2 | Login | `POST /api/auth/login`, `GET /api/me` | token; same account; customer id |
| 3 | Dashboard | `GET /api/dashboard` | name, e-mail, customer id; empty cart `"0.00"`; no orders |
| 4 | Menu | `GET /api/menu` (no token) | items ordered by name in the category; `"3.00"`; all orderable |
| 5 | Add items | `POST /api/cart/items` ×3 | merged cart view; item count |
| 6 | Update quantities | `PUT /api/cart/items/{id}` (raise; 0 removes) | quantities and lines |
| 7 | Cart subtotal | `GET /api/cart` | `"19.75"` = 3 × 4.25 + 2 × 3.50; line total `"12.75"` |
| 8 | Checkout | `POST /api/checkout` + `Idempotency-Key`, `tok_visa` | `PAID`, total `"19.75"`, payment `COMPLETED`, order and receipt number formats |
| 9 | Confirmation | `GET /api/orders/{id}` | same number and receipt; lines and historical prices; `paidAt`; no retry |
| 10 | History | `GET /api/orders`, `GET /api/dashboard` | the order listed; dashboard shows it `PAID` with its receipt; the cart was checked out |
| 11 | Logout | `POST /api/auth/logout`, then 5 protected GETs | 401 with `WWW-Authenticate: Bearer` everywhere; the menu stays public |

Every money field in every response of the journey is asserted to be a JSON string with two decimals.

**Additional scenarios**

| Test | Scenario |
|---|---|
| `declinedPaymentFollowedByASuccessfulRetry` | `tok_decline` → `AWAITING_PAYMENT`/`FAILED`/`canRetryPayment`; retry with `tok_visa` → `PAID` with receipt; a second retry → 409 |
| `anUnknownPaymentOutcomeStaysPending` | `tok_error` → `PAYMENT_PENDING`; retry → 409 "unknown outcome"; repeating the checkout does not retry; order and dashboard still pending |
| `duplicateCheckoutRequestsWithTheSameKeyCreateOneOrder` | 4 simultaneous checkouts with one key → one order (others 200 with the same order or 409 "already in progress"); a later repeat → the same paid order; history has one order |
| `unauthenticatedRequestsAre401` | all 12 protected endpoints without a token, plus a forged token → 401 envelope; wrong login → 401 `Invalid email or password` |
| `signedInStaffWithoutACustomerProfileGet403` | a barista signs in over HTTP (`/api/me` 200), then dashboard, cart, add to cart, checkout, orders → 403 |
| `customersCannotAccessOtherCustomersOrders` | another customer's order → 404 on read and on payment retry (same as a missing order); empty history and dashboard; the owner's order unchanged |
| `checkoutWithAnUnavailableItemAndWithAnEmptyCart` | empty cart → 409 `The cart is empty`; an item made unavailable → cart flags it, subtotal excludes it, checkout 409 naming it, no order, cart unchanged; after removing it checkout succeeds |
| `moneyIsAlwaysAnExactTwoDecimalString` | `price`, `unitPrice`, `lineTotal`, `subtotal`, `total` across menu, cart, order, history and dashboard are two-decimal strings (`"3.00"`, `"9.00"`) |

### `e2e.JourneyAcrossRestartEndToEndTest` (file database under `target/`)

Starts the full web application, registers, logs in, buys (`PAID`), fills a new cart, changes a menu price, shuts
down, starts again **on the same database file**, and checks over HTTP: the old token is 401 (sessions are in
memory by design); after signing in again the cart is identical, the order (historical price, receipt) is identical
and not repriced, history and dashboard show it, and the idempotency key still finds the same order.

### Results

| Check | Result |
|---|---|
| `CustomerJourneyEndToEndTest` | 9 tests, 0 failures |
| `JourneyAcrossRestartEndToEndTest` | 1 test, 0 failures |
| Full suite `mvn clean test` (Java 21.0.13) | **206 tests**, 0 failures, 0 errors (see MILESTONE-2-NOTES.md for repeated runs) |
| Development database `./data/musecafedb` | unchanged by every test run (SHA-256, size and modification time); with it absent, `./data` is not created |

## Manual run against the packaged application

Throwaway database, sample menu loaded on first start, nothing written to `./data`:

```bash
mvn -DskipTests package
```

```bash
java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --spring.datasource.url=jdbc:h2:file:./target/demo/musecafe
```

Then, in another terminal (replace `<token>`, `<id>` and `<orderId>` from the previous responses):

```bash
curl -X POST localhost:8080/api/accounts -H 'Content-Type: application/json' -d '{"email":"jules@example.com","password":"Journey-Pass-1","firstName":"Jules","lastName":"Journey"}'
```

```bash
curl -X POST localhost:8080/api/auth/login -H 'Content-Type: application/json' -d '{"email":"jules@example.com","password":"Journey-Pass-1"}'
```

```bash
curl localhost:8080/api/dashboard -H 'Authorization: Bearer <token>'
```

```bash
curl localhost:8080/api/menu
```

```bash
curl -X POST localhost:8080/api/cart/items -H 'Authorization: Bearer <token>' -H 'Content-Type: application/json' -d '{"menuItemId":"<id>","quantity":2}'
```

```bash
curl -X POST localhost:8080/api/checkout -H 'Authorization: Bearer <token>' -H 'Idempotency-Key: demo-001' -H 'Content-Type: application/json' -d '{"cardToken":"tok_visa"}'
```

```bash
curl localhost:8080/api/orders/<orderId> -H 'Authorization: Bearer <token>'
```

```bash
curl -X POST localhost:8080/api/auth/logout -H 'Authorization: Bearer <token>'
```

### Recorded run (P7, packaged jar, throwaway file database, sample menu)

| Step | Status | Result |
|---|---|---|
| `GET /health` | 200 | `phase: "Milestone 2 - backend API for the customer journey"` |
| Register | 201 | account id |
| Login, `/api/me` | 200 | token (expires in 30 min); customer id |
| Dashboard (new) | 200 | empty cart `"0.00"`, no orders |
| Menu | 200 | 12 sample items (the unavailable one hidden) |
| Add Cappuccino ×1, Butter Croissant ×2, Avocado Toast ×1 | 200 | subtotal `"20.00"` |
| Cappuccino → 2; Avocado Toast → 0 | 200 | subtotal `"16.00"` |
| Checkout `tok_visa` | 200 | `MC-ORD-20261124-7EBD1999`, `PAID`, `"16.00"`, receipt `MC-20261124-5443A159` |
| Same key again | 200 | the same order |
| Confirmation, history, dashboard | 200 | the order with its receipt; dashboard cart empty |
| Logout, then dashboard | 200, 401 | `Authentication required` |
