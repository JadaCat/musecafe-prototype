# Milestone 2 — Backend Development (customer journey)

Branch: `phase-2-backend`, created from `019f560` (the verified end of Milestone 1 on
`phase-1-database-persistence`). Journey: **Login → Dashboard → Menu → Cart → Checkout → Order Confirmation.**

| Phase | Scope | Status |
|---|---|---|
| P1 | HTTP adapter and authentication | Done, approved |
| P2 | Menu persistence | **Done**, awaiting approval |
| P3 | Cart | Not started |
| P4 | Payment persistence and deterministic payment simulation | Not started |
| P5 | Orders and checkout | Not started |
| P6 | Dashboard | Not started |
| P7 | End-to-end journey tests and documentation | Not started |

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

### Provisional additions for later phases (approved design, not yet implemented)

| Package | Types | Relationships |
|---|---|---|
| `cart` | `Cart`, `CartItem`, `CartStatus`, `CartRepository`, `CartService(Impl)`, `CartController` | `Cart` 1 —* `CartItem`; `CartItem` → `MenuItem` (by id); `Cart` → `CustomerProfile` (by customer id); `CartService → MenuService` |
| `order` | `Order`, `OrderItem`, `OrderStatus`, `OrderRepository`, `OrderService(Impl)`, `OrderController` | `Order` 1 —* `OrderItem` (name and price snapshot); `OrderService → CartService`, `→ MenuService`, `→ PaymentService` (`PayableType.ORDER`); `OrderController → AccountService` (customer id from the session) |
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
