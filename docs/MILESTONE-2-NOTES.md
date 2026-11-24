# Milestone 2 — Backend Development (customer journey)

Branch: `phase-2-backend`, created from `019f560` (the verified end of Milestone 1 on
`phase-1-database-persistence`). Journey: **Login → Dashboard → Menu → Cart → Checkout → Order Confirmation.**

| Phase | Scope | Status |
|---|---|---|
| P1 | HTTP adapter and authentication | **Done**, awaiting approval |
| P2 | Menu persistence | Not started |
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
* `Money` has no JSON serializer yet (it would serialize as `{"amount": …, "zero": …}`). P2 adds one before the menu
  is exposed.
* No login rate limiting (prototype). Login timing differs between unknown and known e-mails (no password hash is
  computed for an unknown one); acceptable for the prototype, noted for hardening.
