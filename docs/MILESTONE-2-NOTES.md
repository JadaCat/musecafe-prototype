# Milestone 2 — Backend Development (customer journey)

Branch: `phase-2-backend`, created from `019f560` (the verified end of Milestone 1 on
`phase-1-database-persistence`). Journey: **Login → Dashboard → Menu → Cart → Checkout → Order Confirmation.**

| Phase | Scope | Status |
|---|---|---|
| P1 | HTTP adapter and authentication | Done, approved |
| P2 | Menu persistence | Done, approved |
| P3 | Cart | Done, approved |
| P4 | Payment persistence and deterministic payment simulation | Done, approved (uniqueness corrected in P3, see below) |
| P5 | Orders and checkout | Done, approved (one race corrected in P6, see below) |
| P6 | Dashboard | Done, approved |
| P7 | End-to-end journey tests and documentation | **Done**, awaiting approval |

Approved decisions: Order/Cart design used provisionally; Spring MVC adapter in front of the unchanged
`RequestRouter`; separate `AuthController`; 401 unauthenticated / 403 forbidden; carts stored server-side in H2; no
taxes or fees; simulated card payments only, with deterministic approve/decline/unknown outcomes; loyalty, inventory
deduction and staff order management deferred.

## UML status (D0–D8)

The D0–D8 PlantUML sources are **not available**: no `.puml` file exists in this repository, its history, the
Milestone 1 archive or this environment (`tools/validate_uml.py`, `check_java_vs_uml.py` and
`check_dependencies.py` expect a folder containing `D0.puml` … `D8.puml`). The new classes and relationships are
therefore documented below so the diagrams can be updated later; the tools should be re-run against the updated
diagrams.

### P1 additions (for D1 middleware / D2 account / D0)

| Type | Package | Kind | Relationships |
|---|---|---|---|
| `AuthenticationRequiredException` | `middleware.security` | class, extends `AccessDeniedException` | thrown by `BaseController.requireSession` |
| `AuthController` | `account.controller` | class, extends `BaseController` | uses `AuthenticationManager` (login, logout), `AccountService` (current account) |
| `AuthController.LoginResult` | `account.controller` | record (token, accountId, roles, expiresAt) | built from `Session` |
| `ApiRoutes` | `web` | class | owns route templates; registers each as a `Route` in `RequestRouter` |
| `ApiRoutes.Resolution` (`Matched`, `MethodNotAllowed`, `NoRoute`) | `web` | sealed interface + records | — |
| `ApiRequestMapper` | `web` | class | creates `Request` from `HttpServletRequest` |
| `ApiRequestException` | `web` | class, extends `RuntimeException` | thrown by `ApiRequestMapper` |
| `ApiGatewayController` | `web` | Spring `@RestController` | uses `ApiRoutes`, `ApiRequestMapper`, `RequestRouter`; maps `Response` to HTTP |
| `WebApiConfiguration` | `config` | Spring configuration | wires `RequestRouter`, `AuthorizationManager`, controllers, `ApiRoutes` |

Changed existing type: `BaseController` (D1). `requireSession` now throws `AuthenticationRequiredException`, and
`handleException` maps it to 401 before the existing `AccessDeniedException` → 403 rule. No signature changed.

Dependency edges: `web → middleware.routing`, `web → middleware.security` (none new between business packages);
`account.controller → middleware.security` already existed.

### P2 additions (for D3 menu / D1 / D0)

| Type | Package | Kind | Relationships |
|---|---|---|---|
| `JdbcMenuCategoryRepository` | `menu.repository.jdbc` | class, implements `MenuCategoryRepository` | uses `TransactionalJdbcExecutor` |
| `JdbcMenuItemRepository` | `menu.repository.jdbc` | class, implements `MenuItemRepository` | uses `TransactionalJdbcExecutor` |
| `MoneyJsonModule` | `web` | Jackson `SimpleModule` | serialises `common.Money` |
| `MenuModuleConfiguration` | `config` | Spring configuration | wires the menu repositories, `MenuServiceImpl`, `MenuController`, `SampleMenuData` |
| `SampleMenuData` | `config` | Spring `ApplicationRunner` (development only) | uses `MenuService`, `MenuCategoryRepository`, `TransactionManager` |

Changed existing types (no existing signature changed):
* `MenuCategory`, `MenuItem` (D3): one new persistence-reconstruction constructor each, as `UserAccount` in
  Milestone 1.
* `MenuServiceImpl` (D3): private `inTransaction` also rolls back on `Error`.
* `AccountCredentialVerifier` (D2): constant-work verification (see *Login timing* below); private field only.

### P4 additions (for D4 payment / D1 / D0)

| Type | Package | Kind | Relationships |
|---|---|---|---|
| `JdbcPaymentRepository` | `payment.repository.jdbc` | class, implements `PaymentRepository` | uses `TransactionalJdbcExecutor`; builds `CardPayment`, `CounterPayment`, `Refund`, `Receipt` |
| `PaymentConflictException` | `payment.repository` | class, extends `IllegalStateException` | thrown by `JdbcPaymentRepository` |
| `Payment.StoredState` | `payment.model` | record (nested) | parameter of the reconstruction constructors |
| `CardTokens` | `middleware.payment` | final utility class | used by `PaymentServiceImpl` and `StubCardPaymentProcessor` |
| `ProcessorUnavailableException` | `middleware.payment` | class, extends `RuntimeException` | thrown by `StubCardPaymentProcessor` |
| `PaymentModuleConfiguration` | `config` | Spring configuration | wires `JdbcPaymentRepository`, `StubCardPaymentProcessor`, `PaymentServiceImpl` |

Changed existing types (no existing signature changed): `Payment` (protected reconstruction constructor),
`CardPayment`, `CounterPayment`, `Refund`, `Receipt` (one public reconstruction constructor each);
`PaymentServiceImpl` (token validation via `CardTokens`; private `inTransaction` also rolls back on `Error`);
`StubCardPaymentProcessor` (deterministic outcomes, card-number guard).

### P3 additions (new `cart` package, for D0 and a new cart diagram)

| Type | Package | Kind | Relationships |
|---|---|---|---|
| `Cart` | `cart.model` | class, extends `BaseEntity` | 1 —* `CartItem`; `customerId` → `CustomerProfile` (by id) |
| `CartItem` | `cart.model` | value object | `menuItemId` → `MenuItem` (by id); quantity 1–99; no price |
| `CartStatus` | `cart.model` | enum (`OPEN`, `CHECKED_OUT`) | — |
| `CartRepository` | `cart.repository` | interface, extends `Repository<Cart, UUID>` | `findOpenByCustomer` |
| `CartConflictException` | `cart.repository` | class, extends `IllegalStateException` | thrown by `JdbcCartRepository` |
| `JdbcCartRepository` | `cart.repository.jdbc` | class, implements `CartRepository` | uses `TransactionalJdbcExecutor` |
| `CartService`, `CartServiceImpl` | `cart.service` | interface, class | uses `CartRepository`, `MenuService`, `TransactionManager` |
| `CartView`, `CartView.Line` | `cart.service` | records | built from `Cart` and `MenuItemSummary` |
| `CartController` | `cart.controller` | class, extends `BaseController` | uses `CartService`, `AccountService` (customer id from the session) |
| `CartModuleConfiguration` | `config` | Spring configuration | wires the cart module |

New D0 edges: `cart → menu` (service), `cart → account` (controller only, customer identity), `cart → middleware`.
`menu` and `account` do not depend on `cart`.

### P5 additions (new `order` package; for D0 and a new order diagram)

| Type | Package | Kind | Relationships |
|---|---|---|---|
| `Order` | `order.model` | class, extends `BaseEntity` | 1 —* `OrderItem`; `customerId` → `CustomerProfile`; `cartId` → `Cart`; `paymentId` → `Payment` (the successful one) |
| `OrderItem` | `order.model` | value object | `menuItemId` → `MenuItem`; copies name and unit price |
| `OrderStatus` | `order.model` | enum (`AWAITING_PAYMENT`, `PAYMENT_PENDING`, `PAID`) | — |
| `OrderRepository`, `OrderConflictException` | `order.repository` | interface, exception | — |
| `JdbcOrderRepository` | `order.repository.jdbc` | class | uses `TransactionalJdbcExecutor` |
| `OrderService`, `OrderServiceImpl` | `order.service` | interface, class | uses `OrderRepository`, `CartService`, `MenuService`, `PaymentService`, `TransactionManager` |
| `OrderView`, `ItemsUnavailableException` | `order.service` | record, exception | — |
| `OrderController` | `order.controller` | class, extends `BaseController` | uses `OrderService`, `CustomerIdentity` |
| `CustomerIdentity` | `account.controller` | class | uses `AccountService`, `AuthorizationManager`; used by `CartController`, `OrderController` |
| `CheckedOutCart`, `EmptyCartException` | `cart.service` | record, exception | returned / thrown by `CartService.checkOut` |
| `OrderModuleConfiguration` | `config` | Spring configuration | wires the order module |

Changed existing types (additive only): `Cart.markCheckedOut()`; `CartService.checkOut(UUID)`;
`CartController` now takes `CustomerIdentity` instead of `AccountService` (same behaviour, shared helper);
`ApiRequestMapper` maps the `Idempotency-Key` header. New D0 edges: `order → cart`, `order → menu`,
`order → payment`, `order → account` (controller only). `payment` still does not depend on `order`.

### P6 additions (new `dashboard` package)

| Type | Package | Kind | Relationships |
|---|---|---|---|
| `DashboardView` (`Account`, `CartSummary`, `RecentOrder`) | `dashboard` | records | built from `AccountSummary`, `CartView`, `OrderView` |
| `DashboardService` | `dashboard` | class | uses `AccountService`, `CartService`, `OrderService` (read only) |
| `DashboardController` | `dashboard` | class, extends `BaseController` | uses `DashboardService`, `CustomerIdentity` |
| `DashboardModuleConfiguration` | `config` | Spring configuration | wires the dashboard |

Changed existing type (additive): `OrderService.listRecentOrders(customerId, limit)`; `listOrders` now delegates to
it. New D0 edges: `dashboard → account`, `dashboard → cart`, `dashboard → order`. No new tables.

### Provisional additions for later phases (approved design, not yet implemented)

| Package | Types | Relationships |
|---|---|---|
| `dashboard` | `DashboardController` | uses `AccountService`, `CartService`, `OrderService` |

New D0 edges expected: `cart → menu`, `order → cart`, `order → menu`, `order → payment`, controllers
`→ account` (customer identity). `payment` must not depend on `order`.

## P1 — HTTP adapter and authentication

### Design

* **One entry point.** `ApiGatewayController` handles `/api` and `/api/**`. Each request is resolved by
  `ApiRoutes`, converted by `ApiRequestMapper` and passed to `RequestRouter.dispatch`, so the router's request-boundary
  transaction cleanup (Milestone 1) protects every API call. `/health` is unchanged.
* **Path variables without changing `Route`.** `Route.matches` compares paths exactly. Each HTTP route is registered
  in the router under its template (for example `/api/orders/{orderId}`); `ApiRoutes` matches the real path with
  Spring's `PathPattern`, dispatches with the template as the path, and passes the variables as parameters.
* **Parameters.** Query string (and form fields), then a flat JSON object body, then path variables; later sources
  win, so a path variable cannot be overridden. JSON values must be strings, numbers, booleans or null; numbers keep
  their exact decimal text (`4.50` stays `4.50`). Nested objects or arrays → 400, malformed JSON → 400, other body
  media types → 415, bodies over 64 KB → 413, a repeated query parameter → 400.
* **Token.** `Authorization: Bearer <token>`; another scheme or an empty value counts as no token. No cookies, so
  cross-site request forgery does not apply.
* **Envelope.** Success `{"data": …}` (201 `{"data": {"id": …}}` for created resources); failure
  `{"error": {"status": n, "message": "…"}}`; 401 adds `WWW-Authenticate: Bearer`; unknown path 404; known path with
  the wrong method 405 with `Allow`.
* **401 vs 403.** `AuthenticationRequiredException` (no valid session) → 401; any other `AccessDeniedException`
  (wrong role, not the owner) → 403. It subclasses `AccessDeniedException`, so existing handling is unaffected.
* **Login.** `AuthController` calls the existing `AuthenticationManager.login`, which records the login and audits
  both outcomes. Unknown e-mail, wrong password and deactivated account all return the same 401 body. Sessions are
  the existing in-memory 256-bit tokens (30 minutes by default; lost on restart, by design).

### Endpoints

| Method | Path | Access | Result |
|---|---|---|---|
| POST | `/api/accounts` `{email, password, firstName, lastName, phoneNumber?}` | public | 201 `{id}`; 400 on validation (duplicate e-mail, missing fields) |
| POST | `/api/auth/login` `{email, password}` | public | 200 `{token, accountId, roles, expiresAt}`; 401 `Invalid email or password`; 400 if a field is missing |
| POST | `/api/auth/logout` | signed in | 200; 401 without a valid session |
| GET | `/api/me` | signed in | 200 `{accountId, customerId, email, displayName, roles, active, customer}`; 401 |

The other existing `AccountController` actions (profile, password, staff and role administration) are not mapped:
the journey does not need them.

### Tests added (22)

| Test | Tests | Covers |
|---|---|---|
| `web.ApiRoutesTest` | 4 | template and literal matching with variables; router dispatches the template; 405 with allowed methods; 404; duplicate registration |
| `web.ApiRequestMapperTest` | 6 | flat JSON to parameters with exact decimals; precedence query < body < path; form posts; 400/413/415 bodies; repeated parameter; bearer parsing |
| `middleware.routing.BaseControllerTest` | 3 | 401 for missing, unknown and invalidated sessions; 403 for missing role or ownership; subclass compatibility |
| `web.AuthApiTest` (MockMvc, in-memory H2) | 6 | register → login → me → logout → 401; identical 401 for wrong password, unknown e-mail and deactivated account; sessions invalidated on deactivation; 400 for missing fields and duplicate registration; 404/405/400/415 as JSON; `/health` unchanged |
| `web.ApiGatewayIntegrationTest` (MockMvc, test-only routes) | 3 | path variables reach the controller and cannot be overridden; 401 vs 403 over HTTP; a leaked transaction is rolled back at the request boundary |

### Verification

| Check | Result |
|---|---|
| `mvn clean test`, Java 21.0.13 (local) | 71 run (49 existing + 22 new), 0 failures, 0 errors |
| Development database `./data/musecafedb` | SHA-256, size and modification time unchanged by `mvn clean test`; with it absent, `./data` is not created |
| Real HTTP smoke test (packaged jar on Tomcat, throwaway in-memory database) | register 201, wrong password 401, login 200, `/api/me` 200, logout 200, `/api/me` afterwards 401 with `WWW-Authenticate: Bearer`, `DELETE /api/me` 405 with `Allow: GET` |
| GitHub Actions | see the commit's CI run |

### Notes for later phases

* Timestamps are `LocalDateTime` (server local time, no zone) across the existing model, so `expiresAt` has no
  offset. Acceptable for the prototype; a later API version could expose UTC instants.
* `Money` JSON: resolved in P2 (`MoneyJsonModule`).
* No login rate limiting (prototype). The login timing difference was resolved in P2 (see below).

## Login timing (assessed and fixed at the start of P2)

`AccountCredentialVerifier.verify` computed a PBKDF2 hash (120,000 iterations) only for an existing, active account,
so an unknown e-mail or a deactivated account was answered measurably faster than a wrong password: a timing-based
account-enumeration signal, although the response bodies were already identical.

Fix (one class, private state only): the verifier precomputes one hash of a random value at construction and
compares against it when no account matches, and the password is checked before the active flag. Every attempt now
performs exactly **one** password-hash comparison. Outcomes are unchanged: deactivated accounts still never log in.

`AccountCredentialVerifierTest` counts comparisons (deterministic, not timing-based): exactly one for an unknown
e-mail, a wrong password, a deactivated account and a successful login. It failed before the fix (0 comparisons for
an unknown e-mail). Residual differences (one indexed lookup, and the extra update on a successful login) are small
and the success case is visible from the response anyway. Rate limiting remains out of scope.

## P2 — Menu persistence

### Design

* **Tables** (`schema.sql`, idempotent): `MENU_CATEGORIES` and `MENU_ITEMS`. Items reference their category
  (foreign key, indexed); `PRICE DECIMAL(10,2)` with `CHECK (PRICE > 0)`; `CHECK (ACTIVE OR NOT AVAILABLE)` so a
  retired item can never be stored as available. Timestamps are `TIMESTAMP(9)`.
* **Repositories** follow the Milestone 1 pattern: plain JDBC only through `TransactionalJdbcExecutor`, a fresh
  object per find (reconstruction constructors), `findById` locks the row inside a caller's transaction so
  read-modify-save sequences are serialised.
* **`findOrderable`** returns exactly the items for which `MenuItem.isOrderable()` is true (available and active),
  so the menu listing and `MenuService.isOrderable` (used by the cart in P3) can never disagree. Menu order:
  category display order, category name, item name.
* **Money in JSON**: an exact two-decimal string, `"4.50"`, everywhere (a JSON number would be read as a binary
  double by JavaScript clients). Jackson module only; `Money` is unchanged.
* **`MenuServiceImpl.inTransaction`** rolls back on `RuntimeException | Error`, like `AccountServiceImpl`.
* **`GET /api/menu`** maps to the existing public `MenuController.listMenu` action.

### Sample data (development only)

`SampleMenuData` runs at start-up only when `musecafe.sample-data.enabled=true` (main `application.properties`).
Every automated test runs with `false` (`src/test/resources/config/application.properties`), and
`MenuApiTest` asserts that the runner bean does not exist in the test context and that no sample item is listed.
It writes through `MenuService` (validated, audited with no actor) inside one transaction, only when the menu has no
categories: a restart never duplicates it, existing data is never changed, and a failure part-way leaves nothing.

| Category (display order) | Item | Price | On menu |
|---|---|---|---|
| Coffee (1) | Espresso | 3.00 | yes |
| | Cappuccino | 4.50 | yes |
| | Flat White | 4.75 | yes |
| | Cold Brew | 4.25 | yes |
| Tea & Other Drinks (2) | Matcha Latte | 5.00 | yes |
| | Chai Latte | 4.75 | yes |
| | Hot Chocolate | 4.00 | yes |
| | Pumpkin Spice Latte | 5.25 | **no** (unavailable, demonstrates hiding) |
| Bakery (3) | Butter Croissant | 3.50 | yes |
| | Blueberry Muffin | 3.25 | yes |
| | Almond Biscotti | 2.50 | yes |
| Light Bites (4) | Avocado Toast | 8.50 | yes |
| | Caprese Panini | 9.25 | yes |

### Endpoint

| Method | Path | Access | Result |
|---|---|---|---|
| GET | `/api/menu` | public | 200, array of `{menuItemId, name, price, categoryName, orderable}` in menu order; other methods 405 |

```json
{"data":[{"menuItemId":"4199316e-b796-42d5-a94e-7d1bc0ef3b5d","name":"Cappuccino","price":"4.50","categoryName":"Coffee","orderable":true}, ...]}
```

### Tests added (26)

| Test | Tests | Covers |
|---|---|---|
| `account.service.AccountCredentialVerifierTest` | 2 | one hash comparison per attempt in all four cases; outcomes unchanged |
| `menu.model.MenuReconstructionTest` | 3 | reconstruction keeps identity, state and timestamps; name, price and retired-unavailable rules still apply |
| `menu.repository.jdbc.JdbcMenuRepositoryTest` | 7 | category and item round trips (exact price, nanosecond timestamps, updates without duplicate rows); ordering; `findActive`; `findOrderable` = `isOrderable`; foreign key and check constraints; rollback; `FOR UPDATE` serialises a competing read-modify-save |
| `menu.service.MenuServicePersistenceTest` | 5 | listing with category names; price, availability and retirement persisted; invalid changes write nothing; rollback after a late failure; **`Error` regression** (failed before the fix) |
| `config.SampleMenuDataTest` | 3 | 13 items / 12 listed; idempotent; existing data untouched; failure part-way leaves nothing |
| `web.MenuApiTest` (MockMvc) | 4 | public, ordered, prices as exact strings, only summary fields; unavailable and retired hidden; invalid token ignored, POST 405; sample data absent from the test context |
| `web.MoneyJsonModuleTest` | 2 | `"4.50"`, `"3.00"`, `"0.30"`, half-up rounding; the application `ObjectMapper` uses the module |

### Verification

| Check | Result |
|---|---|
| `mvn clean test`, Java 21.0.13 (local) | 97 run (71 + 26), 0 failures, 0 errors |
| Development database `./data/musecafedb` | SHA-256, size and modification time unchanged; with it absent, `./data` is not created |
| Real HTTP (packaged jar, throwaway file database under `target/`, sample data enabled) | first start: "Sample menu loaded", `GET /api/menu` returns the 12 available items with string prices; restart on the same file: "Menu already has data", identical 12 items; `POST /api/menu` 405 |

### Architectural notes

* `MenuItemSummary` (frozen) carries no description, category id or display order; the menu API therefore shows
  name, price and category name only. Adding fields would be an additive change if the frontend needs them.
* `listOrderableItems` looks up the category name once per item (13 small queries for the sample menu, each a short
  transaction). Fine at prototype scale; an internal optimisation is possible without changing interfaces.
* `MenuItem.isOrderable` ignores the category's active flag, and `findOrderable` deliberately mirrors it. No service
  operation deactivates a category today, so this cannot occur through the application.
* Sample data is enabled by default in the main configuration (the prototype's demo database); a real deployment
  would set `musecafe.sample-data.enabled=false`.

## P4 — Payment persistence

### Schema (`schema.sql`, idempotent)

**`PAYMENTS`** — one row per payment attempt, card and counter in one table (`METHOD_TYPE`), receipt included.

| Column | Type | Notes |
|---|---|---|
| `ID` | UUID | primary key |
| `PAYABLE_ID`, `PAYABLE_TYPE` | UUID, VARCHAR(30) | the order, reservation or event registration paid for (no foreign key: polymorphic) |
| `METHOD_TYPE` | VARCHAR(10) | `CARD` or `COUNTER` |
| `AMOUNT` | DECIMAL(10,2) | `> 0` |
| `DESCRIPTION` | VARCHAR(500) | |
| `STATUS`, `STATUS_REASON` | VARCHAR(20), VARCHAR(500) | `PENDING`, `COMPLETED`, `FAILED`, `VOIDED`, `PARTIALLY_REFUNDED`, `REFUNDED` |
| `COMPLETED_AT` | TIMESTAMP(9) | historical success; set exactly when the status is COMPLETED, PARTIALLY_REFUNDED or REFUNDED (check constraint) |
| `PROCESSOR_REFERENCE`, `PROCESSOR_MESSAGE` | VARCHAR | card payments |
| `CONFIRMED_BY_ACCOUNT_ID`, `CONFIRMED_AT` | UUID, TIMESTAMP(9) | counter payments |
| `RECEIPT_NUMBER`, `RECEIPT_ISSUED_AT` | VARCHAR(40), TIMESTAMP(9) | **unique**; only with `COMPLETED_AT` (check constraint). Receipt amount and method are the payment's own |
| `CREATED_AT`, `UPDATED_AT` | TIMESTAMP(9) | |
| `ACTIVE_PAYABLE_ID` | generated: `PAYABLE_ID` while `PENDING` or once `COMPLETED_AT` is set, else NULL | **unique with `PAYABLE_TYPE`** (`UK_PAYMENTS_ONE_ACTIVE_PER_PAYABLE`): at most one active payment per payable |

H2 has no partial indexes; a unique constraint ignores NULLs. *Corrected in P3:* the first P4 schema had two
narrower generated columns (one open, one successful), which still allowed a new PENDING attempt next to a
successful payment; see "P4 correction" below. Indexes: payable, `COMPLETED_AT`, (`STATUS`, `METHOD_TYPE`, `CREATED_AT`).

**`REFUNDS`** — `ID`, `PAYMENT_ID` (foreign key), `AMOUNT` (`> 0`), `REASON`, `STATUS` (`REQUESTED`, `PROCESSED`,
`REJECTED`), `REQUESTED_BY_ACCOUNT_ID`, `PROCESSED_BY_ACCOUNT_ID` and `PROCESSED_AT` (required unless REQUESTED,
check constraint), `PROCESSOR_REFERENCE`, timestamps; indexed by `PAYMENT_ID`.

### Concurrency and status safety (PH-14)

* **Row lock.** `findById` inside a transaction is `SELECT … FOR UPDATE`; every service write loads through it, so
  read-modify-save sequences on one payment run one after the other (two refund requests, a processor outcome and a
  manual resolution, two manual resolutions).
* **Conditional save.** `save` re-reads the stored status under the lock and accepts only lifecycle transitions
  (PENDING → COMPLETED | FAILED | VOIDED; COMPLETED → PARTIALLY_REFUNDED → REFUNDED; or no change); the update is
  `WHERE STATUS = <stored status>`. The success time and receipt number never change once stored. Refunds are
  inserted if absent and move to PROCESSED or REJECTED only from REQUESTED (`WHERE STATUS = 'REQUESTED'`); a copy
  that does not know a stored refund is stale. Any violation throws `PaymentConflictException` (409), nothing is
  overwritten and the caller's transaction is rolled back.
* **Uniqueness.** A second active (pending or successful) payment for a payable, or a duplicate receipt number, is
  rejected by the database and reported as `PaymentConflictException`, before the processor is called. This closes
  the race PH-14 described: two requests that both pass the service's logical check can no longer both proceed.
* **No processor call inside a transaction** (unchanged rule, now tested on every path): `processCardPayment` and
  `processRefund` reject an active transaction, and the card flow is Tx-A (save PENDING, commit) → processor call
  with no transaction → Tx-B (reload under lock, record the outcome only if still PENDING).

### Payment simulation (`StubCardPaymentProcessor`, `CardTokens`)

| Card token | Processor behaviour | Resulting payment |
|---|---|---|
| any valid token, for example `tok_visa` | approved, reference `STUB-AUTH-<uuid>` | `COMPLETED` with receipt `MC-yyyyMMdd-XXXXXXXX` |
| `tok_decline` | declined | `FAILED` (a new attempt is allowed) |
| `tok_error` | throws `ProcessorUnavailableException` (no answer); nothing stored, a retry fails the same way | `PENDING` (outcome unknown) until a manager uses `resolvePendingCardPayment` |

* **Never a card number.** A token is 1–100 characters of `A–Z a–z 0–9 _ -`. `PaymentServiceImpl` rejects a missing
  or malformed token, and any value containing 12 or more consecutive digits (spaces and dashes ignored), with a
  400-style `ValidationException` **before** any payment is recorded, so the processor never receives one. The stub
  also declines such a value without storing it (second line of defence). Messages never repeat the rejected value.
* Idempotency per payment id (authorizations) and refund id (refunds) is unchanged: the same key with the same details
  replays the stored answer.

### Tests added (29)

| Test | Tests | Covers |
|---|---|---|
| `payment.model.PaymentReconstructionTest` | 3 | card payment with refunds and receipt rebuilt exactly; counter confirmation; impossible stored states rejected |
| `middleware.payment.StubCardPaymentProcessorTest` | 4 | approve / decline / error; replay by key; card numbers declined, not stored, not echoed; token rules |
| `payment.repository.jdbc.JdbcPaymentRepositoryTest` | 8 | card and counter round trips (refunds, receipt, nanosecond timestamps); every finder; database uniqueness (open, successful, receipt); stale copies never overwrite; refund transitions; conflict rolls back the whole transaction; `FOR UPDATE` lock |
| `payment.service.PaymentServicePersistenceTest` | 7 | approved, declined then retried, unknown then resolved; card numbers rejected before anything is recorded; processor never called inside a transaction (spy on every call); counter payments and refunds through REFUNDED; revenue; **`Error` regression** (failed before the fix) |
| `payment.service.PaymentConcurrencyTest` | 4 | two simultaneous payments for one order → one payment, one processor call; two simultaneous resolutions → one applies; two simultaneous refunds → balance never exceeded; a manual resolution during the processor call is never overwritten |
| `payment.PaymentIntegrationTest` (Spring) | 3 | wiring (JDBC repository, stub processor); deterministic outcomes persisted; card numbers rejected |

Mutation checks (temporary edits, reverted): removing the one-open constraint of the first P4 schema made the simultaneous-payment
test fail (both attempts reach the processor); disabling the stale check makes the stale-copy test fail.

### Verification

| Check | Result |
|---|---|
| `mvn clean test`, Java 21.0.13 (local) | 126 run (97 + 29), 0 failures, 0 errors |
| Concurrency and locking tests repeated | 5 consecutive runs, all passing |
| Development database `./data/musecafedb` | SHA-256, size and modification time unchanged; with it absent, `./data` is not created |

### Architectural notes

* `PaymentController` is not wired or routed: its actions are staff-only and the journey reaches payments only
  through checkout (P5).
* The stub keeps its idempotency records in memory (approved scope): after a restart, a `PENDING` payment's
  authorization cannot be replayed from the stub, which is why unknown outcomes are resolved manually.
* An `Error` thrown by the processor itself (not a `RuntimeException`) still propagates from `processCardPayment`
  after Tx-A committed, leaving the payment `PENDING` for manual resolution; no transaction is left open because the
  call happens outside any transaction.
* Revenue refunds still use `findAll()` and are filtered in memory (PH-15, unchanged).
* P5 checkout must call `processCardPayment` outside its own order transaction (it rejects an active transaction) and
  can rely on `findOpenPayment` / `findSuccessfulPayment` to recover after an interruption between the order commit
  and the payment.

## P3 — Shopping cart

### Schema (`schema.sql`, idempotent)

**`CARTS`** — `ID` (primary key), `CUSTOMER_ID` (foreign key to `CUSTOMER_PROFILES.ID`, indexed), `STATUS`
(`OPEN` or `CHECKED_OUT`, check constraint), `CREATED_AT`, `UPDATED_AT`, and the generated column
`OPEN_CUSTOMER_ID` (= `CUSTOMER_ID` while `OPEN`, else NULL) with **`UK_CARTS_ONE_OPEN_PER_CUSTOMER`**: at most
one open cart per customer, enforced by the database.

**`CART_ITEMS`** — primary key (`CART_ID`, `MENU_ITEM_ID`) so a cart has one line per menu item; `CART_ID` foreign
key to `CARTS`; `MENU_ITEM_ID` foreign key to `MENU_ITEMS` (indexed); `QUANTITY` with
`CHECK (QUANTITY BETWEEN 1 AND 99)`; `ADDED_AT` (line order). No price is stored.

### Behaviour

* **Identity.** `CartController` requires a valid session with the `CUSTOMER` role (401 / 403 otherwise) and takes
  the customer id from the session's account (`AccountService.getAccountSummary(...).getCustomerId()`); an account
  without a customer profile gets 403. No customer or cart id is ever read from the request (tested: a
  `customerId` sent in the body or query string is ignored).
* **Quantities.** Adding: 1–99 (default 1), merged into an existing line, at most 99 per line. Updating: 0–99,
  0 removes the line. Anything else is 400.
* **Menu rules.** An unknown item is 404; an unavailable or retired item cannot be added (409). An item that becomes
  unavailable or is retired after being added stays in the cart, shown at its current price with
  `"orderable": false`, is left out of `subtotal`, sets `allItemsOrderable` to false, and can only be lowered or
  removed (raising it is 409). Checkout (P5) will re-check orderability when the order is placed.
* **Prices.** Always the current menu price, as exact strings; `lineTotal = unitPrice × quantity`;
  `subtotal` = sum of orderable lines.
* **Persistence.** The cart is in H2 and survives restarts (`CartPersistenceAcrossRestartTest`). Viewing never
  creates a cart; the first addition does. Clearing keeps the (empty) cart open.
* **Concurrency.** Every change runs in one transaction that first locks the customer's open cart row
  (`FOR UPDATE`), so concurrent changes are applied one after another and none is lost. Two simultaneous first
  additions (no row to lock yet) can both try to create a cart: the database accepts one, the other gets
  `CartConflictException` and is retried once against the cart that now exists, so both changes are kept.
* **Menu checks outside the cart transaction.** Inside a transaction the menu repository locks the item row;
  orderability is therefore read before the cart transaction and the view is built after commit, so customers do not
  queue on popular items. Whether an update raises a quantity is decided under the cart lock.

### Endpoints

| Method | Path | Body | Result |
|---|---|---|---|
| GET | `/api/cart` | — | 200 cart view (`cartId` null and no lines if the customer has no cart yet) |
| POST | `/api/cart/items` | `{menuItemId, quantity?}` | 200 cart view; 400 quantity; 404 unknown item; 409 unavailable or retired |
| PUT | `/api/cart/items/{menuItemId}` | `{quantity}` (0–99) | 200 cart view; 404 not in cart; 409 raising an unavailable item |
| DELETE | `/api/cart/items/{menuItemId}` | — | 200 cart view; 404 not in cart |
| DELETE | `/api/cart` | — | 200 empty cart view |

All need `Authorization: Bearer <token>` of a customer (401 / 403 otherwise). Example (real server, sample menu):

```json
{"data":{"cartId":"b903993c-aade-4d52-a83b-d765c78af94d",
  "items":[{"menuItemId":"73be360a-…","name":"Cappuccino","categoryName":"Coffee","unitPrice":"4.50","quantity":2,"lineTotal":"9.00","orderable":true},
           {"menuItemId":"ba1d3cf5-…","name":"Butter Croissant","categoryName":"Bakery","unitPrice":"3.50","quantity":3,"lineTotal":"10.50","orderable":true}],
  "itemCount":5,"subtotal":"19.50","allItemsOrderable":true}}
```

### Tests added (22, plus 1 P4 regression test)

| Test | Tests | Covers |
|---|---|---|
| `cart.model.CartTest` | 4 | merging and line order; 1–99 and the merge limit; 0 removes, missing lines 404; reconstruction, a checked-out cart cannot change |
| `cart.repository.jdbc.JdbcCartRepositoryTest` | 4 | round trip and line replacement; **one open cart per customer** (database); foreign keys and quantity checks; `FOR UPDATE` lock |
| `cart.service.CartServicePersistenceTest` | 5 | current prices after a price change; unknown, unavailable, retired items rejected; items becoming unavailable shown not orderable, lower/remove only; quantity rules; clearing and isolation between customers |
| `cart.service.CartConcurrencyTest` | 3 | two simultaneous first additions → one cart, both items; 4 workers × 10 additions → none lost; additions and quantity changes interleaved → none lost |
| `web.CartApiTest` (MockMvc) | 4 | full journey with exact string prices; 409 / 404 rules over HTTP; 400 for invalid input; 401 / 403 and the customer always taken from the session |
| `CartPersistenceAcrossRestartTest` | 1 | the cart survives an application restart on the same database file |
| `payment.service.PaymentConcurrencyTest` (+1) | 1 | P4 regression, see below |

Mutation checks (temporary edits, reverted): without `UK_CARTS_ONE_OPEN_PER_CUSTOMER` two open carts were created;
without the row lock 5 of 21 concurrent additions were lost and quantity changes overwrote additions; without the
retry the losing first addition failed with `CartConflictException`.

### P4 correction found while running the P3 suite

`PaymentConcurrencyTest` failed intermittently (2 of 4 full runs). Cause: two attempts for one order both passed the
service's "no open or successful payment" check; the first then **completed** before the second inserted its row, so
the second was a new PENDING attempt that broke neither P4 constraint (one open, one successful), and it was sent to
the processor: a second charge for a paid order, rejected only when recording a second success.

Fix (schema and repository only; the processor is unchanged): one rule, **at most one active payment per payable**,
where active means PENDING or ever successful (`ACTIVE_PAYABLE_ID`, `UK_PAYMENTS_ONE_ACTIVE_PER_PAYABLE`). It covers
the two P4 rules and the missing combination in one atomic check, so the delayed attempt is rejected before the
processor is called. Idempotent `ALTER TABLE … IF NOT EXISTS` statements add it to databases created by the first P4
schema (verified on such a database). The repository reports "has already been paid" or "already has an open
payment" by checking which applies.

`aDelayedSecondAttemptForAnOrderPaidInTheMeantimeNeverReachesTheProcessor` reproduces the sequence
deterministically; against the first P4 schema it fails (2 processor calls). The original race test now asserts
the essential guarantee (one payment, one processor call) and accepts either conflict message, since which one
applies depends on timing.

### Verification

| Check | Result |
|---|---|
| `mvn clean test`, Java 21.0.13 (local) | 148 run (126 + 22), 0 failures, 0 errors; **4 consecutive full runs** passing |
| Payment and cart concurrency tests repeated | 10 consecutive runs, all passing |
| Development database `./data/musecafedb` | SHA-256, size and modification time unchanged; with it absent, `./data` is not created |
| Real HTTP (packaged jar, throwaway file database, sample menu) | register, login, empty cart, add, merge, update, 400 for quantity 100, 401 without a token; after a restart the same cart (id, lines, prices); remove a line; clear |

### Architectural notes

* The cart reads the menu item for every line when it is shown (two small queries per line, outside any
  transaction). Fine at prototype scale.
* The number of different lines in a cart is not limited (each line is at most 99).
* `CartStatus.CHECKED_OUT` exists for P5; nothing sets it yet.
* Carts of deactivated customers are kept (no clean-up); they are unreachable because the customer cannot sign in.

## P5 — Orders and checkout

### Schema (`schema.sql`, idempotent)

**`ORDERS`** — `ID`; `ORDER_NUMBER` (unique, `MC-ORD-yyyyMMdd-XXXXXXXX`); `CUSTOMER_ID` (foreign key to
`CUSTOMER_PROFILES`); `CART_ID` (foreign key to `CARTS`, **unique: one order per cart**); `IDEMPOTENCY_KEY`
(**unique with `CUSTOMER_ID`**); `STATUS` (`AWAITING_PAYMENT`, `PAYMENT_PENDING`, `PAID`); `SUBTOTAL`, `TOTAL`
(`> 0`, `TOTAL = SUBTOTAL`: no taxes or fees); `PAYMENT_ID` (foreign key to `PAYMENTS`, the successful payment) and
`PAID_AT`, set exactly when `PAID` (check constraint); timestamps. Index (`CUSTOMER_ID`, `CREATED_AT`).

**`ORDER_ITEMS`** — primary key (`ORDER_ID`, `LINE_NUMBER`); `MENU_ITEM_ID` (foreign key, indexed); copied
`ITEM_NAME` and `UNIT_PRICE` (`> 0`); `QUANTITY` (1–99); `LINE_TOTAL` with `CHECK (LINE_TOTAL = UNIT_PRICE * QUANTITY)`.

Payments for an order are the P4 `PAYMENTS` rows with `PAYABLE_TYPE = 'ORDER'` and `PAYABLE_ID = ORDERS.ID`; the
P4 rule "one active payment per payable" is what makes a second charge impossible.

### Checkout

1. **Validate** the `Idempotency-Key` (required, 1–100 of `A–Z a–z 0–9 . _ : -`) and the card token
   (`CardTokens`; a card number is rejected) before anything is written.
2. **Existing order?** If (customer, key) already has an order, it is used (no new order, no new cart change).
3. **Order transaction** (one transaction): `CartService.checkOut` locks the open cart (P3 lock), rejects an empty
   cart and marks it `CHECKED_OUT`; each menu item is then locked **in id order** (no deadlock between two
   checkouts) and re-checked; any unavailable item → 409 listing them, and everything rolls back (the cart stays open
   with its contents); names and current prices are copied into a new `AWAITING_PAYMENT` order; commit.
4. **Payment, outside any transaction** (`PaymentService.processCardPayment`, P4: save PENDING, call the processor
   with no transaction, record the outcome). Started only if the order has **never had a payment attempt**.
5. **Reconcile**: the order status is derived from its payments — successful → `PAID` (with the payment id),
   pending → `PAYMENT_PENDING`, otherwise `AWAITING_PAYMENT`. This runs before every payment decision and on every
   read, and writes only when the status changes.

The response is 200 with the order for every payment outcome (the order exists either way); `status`, `payment`
and `canRetryPayment` tell the client what happened.

### Idempotency and recovery

| Situation | What a repeated `POST /api/checkout` with the same key does |
|---|---|
| Order paid | Returns it; no charge |
| Order committed, payment never started (interruption after step 3) | Starts the payment once: this is the recovery path |
| Payment completed but the order row was not updated (interruption after step 4) | Returns it as `PAID` (reconciled from the payment); no charge |
| Last attempt declined | Returns it unchanged (`canRetryPayment: true`); a retry is explicit: `POST /api/orders/{id}/payment` |
| Outcome unknown (`PAYMENT_PENDING`) | Returns it unchanged; never retried automatically |
| Two identical requests at once | One order (the second waits on the cart lock, then finds the order by key); one payment (P4 rule); the late one returns the order or 409 "already in progress" |

`POST /api/orders/{orderId}/payment` makes a new attempt only after a confirmed decline (or if no attempt was ever
made): a paid order → 409 "already been paid"; a pending outcome → 409 until it is resolved
(`PaymentService.resolvePendingCardPayment`, staff); after resolution the order follows the payment.

### Endpoints

| Method | Path | Body / headers | Result |
|---|---|---|---|
| POST | `/api/checkout` | `Idempotency-Key` header; `{cardToken}` | 200 order; 400 missing/invalid key or token; 409 empty cart or unavailable items |
| POST | `/api/orders/{orderId}/payment` | `{cardToken}` | 200 order; 409 already paid or payment pending; 404 not the customer's |
| GET | `/api/orders/{orderId}` | — | 200 order (the confirmation, with receipt number); 404 not the customer's |
| GET | `/api/orders` | — | 200 the customer's orders, newest first |

Signed-in customers only (401 / 403); the customer always comes from the session (`CustomerIdentity`); another
customer's order is 404, indistinguishable from a missing one. The idempotency key is read only from the header (a
body or query value is ignored). Example (real server, sample menu):

```json
{"data":{"orderId":"…","orderNumber":"MC-ORD-20261124-D3823878","status":"PAID",
  "items":[{"lineNumber":1,"name":"Cappuccino","unitPrice":"4.50","quantity":2,"lineTotal":"9.00",…},
           {"lineNumber":2,"name":"Butter Croissant","unitPrice":"3.50","quantity":1,"lineTotal":"3.50",…}],
  "subtotal":"12.50","total":"12.50","placedAt":"…","paidAt":"…",
  "payment":{"paymentId":"…","status":"COMPLETED","statusReason":null,"receiptNumber":"MC-20261124-007D145E",…},
  "canRetryPayment":false}}
```

### Tests added (37)

| Test | Tests | Covers |
|---|---|---|
| `order.model.OrderTest` | 4 | line order and totals; invalid orders and lines; status transitions (PAID terminal); reconstruction checks |
| `order.repository.jdbc.JdbcOrderRepositoryTest` | 5 | round trip, only the payment status changes; one order per (customer, key) and per cart; a stale copy never un-pays an order; database checks (line total, PAID fields, total = subtotal); newest first, `FOR UPDATE` lock |
| `order.service.OrderServicePersistenceTest` | 15 | success with receipt; decline then retry; unknown outcome (no retry, reconciled after resolution); pending resolved as declined then retried; empty cart; unavailable item (nothing changes); historical prices; duplicate key; invalid key / card number write nothing; interruption before the payment (recovered by repeating); interruption after the payment (reconciled, never re-charged); paid order never charged again; ownership; rollback of the order transaction; history newest first |
| `order.service.OrderConcurrencyTest` | 6 | same key at once → one order, one payment; different keys at once → one order (cart lock); cart additions during checkout never lost; two retries at once → one charge (P4 rule); a late duplicate after payment returns the paid order (**regression**); 8 identical requests at once |
| `web.OrderApiTest` (MockMvc) | 4 | checkout, confirmation, history, same key, paid-order retry 409; decline → retry, pending → 409; header-only key, card number 400, empty cart 409; ownership 404, 401, 403 |
| `OrderPersistenceAcrossRestartTest` | 1 | orders, prices, receipts and history survive a restart; the key still finds the order; retry after restart |
| `cart.model.CartTest` (+1), `web.ApiRequestMapperTest` (+1) | 2 | `markCheckedOut`; `Idempotency-Key` header mapping |

### Defects found and fixed during P5 verification

* **Late duplicate checkout failed instead of returning the paid order.** A duplicate request that had decided to
  pay (no attempt yet) but reached the payment module after the other request paid was refused by the payment
  service's own check with a plain `IllegalStateException`, which checkout did not handle (it only handled the
  database's `PaymentConflictException`). Nothing was charged twice. Fix: when the payment module refuses, decide
  from the reconciled payments (paid → return the order; pending → 409 "already in progress"). Regression test
  `aDuplicateCheckoutThatReachesThePaymentAfterTheOrderWasPaidReturnsThePaidOrder` fails before the fix.
* **A too-lenient test.** The same-key race test accepted any `IllegalStateException` from the losing request, so it
  also accepted "The cart is empty" (`EmptyCartException`); it now requires the order or "already in progress".

Mutation checks (temporary edits, reverted): without the re-lookup by key after a lost race, the same-key test fails
("The cart is empty"); paying on every repeated checkout makes the decline-replay test fail (a second charge).

### Verification

| Check | Result |
|---|---|
| `mvn clean test`, Java 21.0.13 (local) | 185 run (148 + 37), 0 failures, 0 errors; 4 consecutive full runs passing, and once more after a worker restart |
| Order, cart and payment concurrency tests repeated | 10 consecutive runs, all passing |
| Development database `./data/musecafedb` | SHA-256, size and modification time unchanged; with it absent, `./data` is not created |
| Real HTTP (packaged jar, throwaway file database, sample menu) | 400 without `Idempotency-Key`; paid checkout with receipt; same key → same order; decline → retry → paid; paid retry 409; `tok_error` → `PAYMENT_PENDING`, retry 409; empty cart 409; after a restart all three orders listed with their payments and receipts |

### Architectural notes (unresolved, for review)

* **Staff tools for pending payments are not exposed.** A `PAYMENT_PENDING` order needs
  `PaymentService.resolvePendingCardPayment`, which exists but has no HTTP route (`PaymentController` is not wired:
  staff order management is out of scope). Until then an unknown outcome can only be resolved in code.
* **Checkout answers 200, not 201/402.** `Response` has no "created with body" form; the body carries the outcome.
* **Checkout locks the menu rows of the cart's items** for the length of the order transaction (deliberate: the
  prices copied cannot change mid-checkout; lock order is by id). A long-running price change and a checkout of the
  same item wait for each other briefly.
* **Repeated checkouts ignore the new cart**: the key identifies the original checkout; a different cart needs a new
  key (documented behaviour, like most payment APIs).
* **Reads can write**: `GET /api/orders/{id}` and `GET /api/orders` reconcile and may update an order's status
  (only when it changes).
* Order numbers are random (8 hex characters per day); a collision is rejected by the database and surfaces as an
  error, without a retry.

## P6 — Customer dashboard

### Design

`GET /api/dashboard` combines three existing reads and adds no business logic and no tables:

| Section | Source | Fields |
|---|---|---|
| `account` | `AccountService.getAccountSummary` | `customerId`, `name` (full name), `email` |
| `cart` | `CartService.getCart` (current prices; nothing is created) | `cartId` (null without an open cart), `itemCount`, `subtotal` (orderable lines), `allItemsOrderable` |
| `recentOrders` | `OrderService.listRecentOrders(customer, 5)` (each order reconciled with its payments, as everywhere else) | `orderId`, `orderNumber`, `status`, `total`, `placedAt`, `receiptNumber` (null unless paid) |

`listRecentOrders` limits **before** reconciling and reading payments, so the dashboard reconciles at most five
orders; `listOrders` is now `listRecentOrders(customer, MAX)` and keeps its behaviour.

Access: a signed-in session (401 otherwise) with the `CUSTOMER` role and a customer profile (403 otherwise, through
`CustomerIdentity`). The account and customer come only from the session; no request parameter is read (tested:
a `customerId` in the query string is ignored). Money is the usual exact two-decimal string.

### Example (real server, sample menu)

```json
{"data":{
  "account":{"customerId":"c90edd55-d43b-4d83-8a69-ef034270179d","name":"Dana Demo","email":"dana.demo@example.com"},
  "cart":{"cartId":"c69b9a6e-fb36-4d8c-b214-e525554d6d50","itemCount":3,"subtotal":"12.25","allItemsOrderable":true},
  "recentOrders":[
    {"orderId":"106b2124-…","orderNumber":"MC-ORD-20261124-74E36409","status":"AWAITING_PAYMENT","total":"5.00",
     "placedAt":"2026-11-24T03:36:56.074480176","receiptNumber":null},
    {"orderId":"8924e141-…","orderNumber":"MC-ORD-20261124-8B893D62","status":"PAID","total":"9.50",
     "placedAt":"2026-11-24T03:36:55.998108404","receiptNumber":"MC-20261124-7A1B560E"}]}}
```

A new customer gets `"cart":{"cartId":null,"itemCount":0,"subtotal":"0.00","allItemsOrderable":true}` and
`"recentOrders":[]`.

### Tests added (11)

| Test | Tests | Covers |
|---|---|---|
| `dashboard.DashboardServiceTest` | 6 | new customer (empty cart, no orders, no cart created); cart summary with several items and after an item becomes unavailable; five most recent of six orders, newest first, receipts only when paid; status after payment reconciliation (pending → resolved → PAID); isolation between customers; staff and administrator accounts (no profile) refused |
| `web.DashboardApiTest` (MockMvc) | 4 | empty dashboard JSON; money as exact strings and only the summary fields; 401 (no / invalid token, `WWW-Authenticate`) and 403 (manager); a `customerId` in the request is ignored, each customer sees only their own data |
| `order.service.OrderServicePersistenceTest` (+assertions) | — | `listRecentOrders` limit and validation |
| `order.service.OrderConcurrencyTest` (+1) | 1 | P5 regression, see below |

### P5 correction found while running the P6 suite

`OrderConcurrencyTest.twoSimultaneousCheckoutsWithTheSameKey…` failed once. When a payment attempt was refused because
another attempt was pending, checkout checked "is the order paid?" and then "is a payment still open?"; if the other
attempt completed between those two reads, neither matched and the raw refusal ("already has an open payment")
reached the duplicate request instead of its paid order. Nothing was charged twice. Fix: check "still open" first,
then reconcile (payments only move forward, so this order cannot miss the transition); if the other attempt finished
without success, say so explicitly. `aRefusedPaymentWhoseCompetitorCompletesMeanwhileReturnsThePaidOrder` completes
the competing attempt exactly in that window and fails with the P5 order of checks.

### Verification

| Check | Result |
|---|---|
| `mvn clean test`, Java 21.0.13 (local) | 196 run (185 + 11), 0 failures, 0 errors; 4 consecutive full runs |
| Order, cart and payment concurrency tests repeated | 10 consecutive runs (and 15 runs of the order tests after the fix) |
| Development database `./data/musecafedb` | SHA-256, size and modification time unchanged; with it absent, `./data` is not created |
| Real HTTP (packaged jar, throwaway database, sample menu) | new customer: valid empty dashboard; after a paid and a declined order and a new cart: cart summary and both orders newest first, receipt only on the paid one; no token: 401 |

### Architectural notes

* The dashboard reconciles up to five orders on each request (it may update their stored status, only on a
  change), and reads the menu once per cart line, as the cart and order reads already do.
* `placedAt` is the server's local time without a zone (`LocalDateTime`, as everywhere in the model).
* The repository still loads all of a customer's orders before the limit is applied (the payment work is limited);
  a `LIMIT` query would be an internal optimisation for long order histories.

## P7 — End-to-end testing and backend documentation

### End-to-end tests

* `e2e.CustomerJourneyEndToEndTest` (9 tests): the real application on a random port (real Tomcat), driven over
  HTTP by `e2e.ApiClient` (`java.net.http.HttpClient`, no proxy). `completeCustomerJourneyOverHttp` runs
  registration → login → dashboard → menu → add several items → change quantities → cart subtotal → checkout
  (`tok_visa`) → confirmation and receipt → history (and dashboard) → logout → 401, as one continuous workflow, and
  checks every money field on the way. Eight more tests: decline then retry; unknown outcome stays pending;
  4 simultaneous checkouts with one key → one order; 401 on all 12 protected endpoints; 403 for a barista;
  another customer's orders → 404; unavailable item and empty cart; money formatting across all responses.
* `e2e.JourneyAcrossRestartEndToEndTest` (1 test): the full web application twice on the same throwaway file
  database: the old token is 401, the cart and the order (historical price, receipt, idempotency key) are intact.

Details: [`END-TO-END-TESTING.md`](END-TO-END-TESTING.md).

### Other changes

* `/health` reports `"phase": "Milestone 2 - backend API for the customer journey"` (was "Phase 0 - project
  scaffold"); asserted in `AuthApiTest`.
* New documents: [`API-REFERENCE.md`](API-REFERENCE.md), [`FRONTEND-INTEGRATION.md`](FRONTEND-INTEGRATION.md),
  [`END-TO-END-TESTING.md`](END-TO-END-TESTING.md). README rewritten for the current state; `PLACEHOLDERS.md`
  summarises what Milestone 2 resolved and what is still open.
* No production code changed except the health label: P7 found no backend defect.

### Frontend readiness (summary)

Ready, no blocking gaps (see `FRONTEND-INTEGRATION.md`). Verified with a probe: a static `index.html` under
`static/` is served at `/` from the same origin as `/api` (no CORS needed; a cross-origin preflight is refused with
403); client-side routes such as `/menu` are not forwarded to `index.html` yet (Spring's 404). Gaps: no menu item
description; single-message validation errors; no staff route to resolve pending payments; profile and password
actions not routed.

### Verification

| Check | Result |
|---|---|
| `mvn clean test`, Java 21.0.13 (local) | 206 run (196 + 10), 0 failures, 0 errors; full runs repeated (see report) |
| Development database `./data/musecafedb` | unchanged (SHA-256, size, modification time); with it absent, `./data` is not created |
| Packaged jar, throwaway file database, sample menu | the complete journey by `curl`: register 201; login; dashboard; menu (12 items); 3 additions; 2 quantity changes; subtotal `"16.00"`; checkout `PAID` with receipt; same key → same order; confirmation; history; dashboard; logout; dashboard 401 |

## Milestone 2 summary

| Phase | Delivered |
|---|---|
| P1 | HTTP adapter (`/api/**` → `RequestRouter`), 401 vs 403, register / login / logout / me; login timing made uniform in P2 |
| P2 | Menu persistence, `GET /api/menu`, Money as exact strings, development sample menu; `MenuServiceImpl` Error fix |
| P3 | Server-side cart with one open cart per customer and no lost updates |
| P4 | Payment persistence (PH-14), deterministic payment simulation, card numbers never processed; `PaymentServiceImpl` Error fix |
| P5 | Orders and checkout: price snapshots, idempotency, recovery, one charge per order |
| P6 | Customer dashboard |
| P7 | End-to-end tests over real HTTP, API / frontend / testing documentation |

Defects found and fixed during Milestone 2 verification (each with a regression test that failed before the fix):
P1 decimal precision in JSON bodies; P4 → P3 a new pending payment next to a successful one (possible second charge);
P5 a late duplicate checkout failing instead of returning the paid order; P5 → P6 a refused payment missing a
concurrent completion. Final test count: 206.
