# Muse Café Prototype

CEN 4021 Software Engineering II — Muse Café: Café and Creative Workspace Management System.

A Spring Boot 3.3 / Java 21 backend built around the existing J1–J3 Java business logic, with H2 persistence, a
JSON API and a vanilla HTML/CSS/JavaScript website (served by the same application) for the customer journey:

**Login → Dashboard → Menu → Cart → Checkout → Order Confirmation**

| Milestone | Scope | Branch | Status |
|---|---|---|---|
| Phase 0 | Maven / Spring Boot scaffold, `/health` | `main` | done |
| Milestone 1 | Database persistence for accounts; physical JDBC transactions | `phase-1-database-persistence` | done |
| Milestone 2 | Backend API for the customer journey (auth, menu, cart, payments, checkout, orders, dashboard) and end-to-end tests | `phase-2-backend` | done |
| Milestone 3 | Customer website: F1 architecture and design system; F2 login, registration and dashboard; F3 menu; F4 cart; F5 checkout and order confirmation; F6 order history | `phase-3-frontend` | done |
| Milestone 4 | Frontend–backend integration and system verification: full-journey and site-audit browser tests, defects fixed | `phase-3-frontend` | done |
| Milestone 5 | Functional testing and test documentation (Deliverable 5): T1 test matrix, T2 execution and evidence, T3 final report | `phase-3-frontend` | done |
| Milestone 6 | Final deliverable preparation (Deliverable 5): D1 user journey map and requirements traceability; D2 prototype demonstration preparation; D3 report corrections; D4 presentation and macOS demonstration launcher; D5 final audit and integration into `main` by pull request | `phase-3-frontend` → `main` | done |

Notes per milestone: [`docs/MILESTONE-1-NOTES.md`](docs/MILESTONE-1-NOTES.md),
[`docs/MILESTONE-2-NOTES.md`](docs/MILESTONE-2-NOTES.md),
[`docs/MILESTONE-3-NOTES.md`](docs/MILESTONE-3-NOTES.md),
[`docs/MILESTONE-4-NOTES.md`](docs/MILESTONE-4-NOTES.md).

## Documentation

| Document | Contents |
|---|---|
| [`docs/API-REFERENCE.md`](docs/API-REFERENCE.md) | Every endpoint, authentication, request and response formats, errors, payment simulation |
| [`docs/FRONTEND-ARCHITECTURE.md`](docs/FRONTEND-ARCHITECTURE.md) | The website: page-per-screen structure, API client, design system, tests |
| [`docs/FRONTEND-INTEGRATION.md`](docs/FRONTEND-INTEGRATION.md) | How the website uses the API, same-origin deployment, readiness and open decisions |
| [`docs/END-TO-END-TESTING.md`](docs/END-TO-END-TESTING.md) | The end-to-end tests, a manual journey with `curl`, recorded results |
| [`docs/MILESTONE-2-NOTES.md`](docs/MILESTONE-2-NOTES.md) | Design, schema and verification per phase (P1–P7), new types for the UML update |
| [`docs/MILESTONE-3-NOTES.md`](docs/MILESTONE-3-NOTES.md) | Website phases (F1–F6), verification and defects found |
| [`docs/MILESTONE-4-NOTES.md`](docs/MILESTONE-4-NOTES.md) | Integration verification: full journey, site audit, payment safety, security, accessibility, defects fixed |
| **[`docs/DELIVERABLE-5-FUNCTIONAL-TESTING.md`](docs/DELIVERABLE-5-FUNCTIONAL-TESTING.md)** | **Deliverable 5 final functional testing report**: overview, environment, strategy, all 20 test cases with results, defect DEF-T2-01, traceability, limitations, conclusion |
| **[`docs/DELIVERABLE-5-USER-JOURNEY.md`](docs/DELIVERABLE-5-USER-JOURNEY.md)** | **Deliverable 5 §5.1 user journey map**: stakeholders, nine journey phases, journey map and flow diagrams ([`docs/diagrams/`](docs/diagrams/)), error paths, traceability to screens, endpoints, FC IDs and TC-01–TC-20 |
| **[`docs/DELIVERABLE-5-PROTOTYPE-DEMO.md`](docs/DELIVERABLE-5-PROTOTYPE-DEMO.md)** | **Deliverable 5 §5.2 prototype demonstration guide**: scope, startup on a clean demo database, timed walkthrough with exact actions, expected responses, optional error scenarios, troubleshooting, the macOS double-click launcher, CI verification (runs #29, #33) and limitations |
| [`docs/FUNCTIONAL-TEST-MATRIX.md`](docs/FUNCTIONAL-TEST-MATRIX.md) | Milestone 5: the 20 functional test cases, traceability and coverage |
| [`docs/test-evidence/`](docs/test-evidence/README.md) | Milestone 5 test execution evidence: environment, results per suite and per test case, logs, screenshots, limitations, manual checklist |
| [`docs/PLACEHOLDERS.md`](docs/PLACEHOLDERS.md) | What is still a placeholder or limitation |

## Quick start

Prerequisites: **Java 21** and **Maven 3.9+**.

```bash
java -version
```

```bash
mvn -version
```

On macOS with Homebrew, if either is missing:

```bash
brew install openjdk@21 maven
```

```bash
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"; export PATH="$JAVA_HOME/bin:$PATH"
```

### Build and test

```bash
mvn clean test
```

Expected: `BUILD SUCCESS`, 219 tests in 42 test classes. Tests use private in-memory (or `target/`) H2 databases
and **never** touch the development database in `./data`; CI fails if a test run creates it.

The website's JavaScript unit tests need only Node.js 18+ (no npm packages):

```bash
node --test src/test/js/*.test.mjs
```

GitHub Actions runs both on every push (`.github/workflows/ci.yml`). A second job, **Demonstration verification**, runs
only when started by hand (Actions → CI → Run workflow): it packages the jar and runs all the browser suites below,
including the demonstration, on a throwaway database, and uploads the screenshots. It then packages the tested jar
with a double-click macOS launcher (artifact `musecafe-demo-mac`, from [`tools/mac-demo/`](tools/mac-demo/)), starts
it once on a throwaway database to check it, and uploads it. That package runs the prototype on a Mac with Java 21
only; see [`docs/DELIVERABLE-5-PROTOTYPE-DEMO.md`](docs/DELIVERABLE-5-PROTOTYPE-DEMO.md#3-environment-and-startup-instructions).

The Playwright browser tests (`src/test/browser/`: the scripted demonstration, the full customer journey, a whole-site
audit, the F2–F6 page suites, the Milestone 5 coverage-gap and lifecycle suites, the supplementary scenarios M-01–M-06, and the DEF-M-01 regression suite in Chromium and WebKit) run locally against the packaged application on a
throwaway database. They need Playwright with Chromium:

```bash
tools/run-browser-tests.sh
```

See [`docs/MILESTONE-4-NOTES.md`](docs/MILESTONE-4-NOTES.md#how-to-run-the-verification).

### Run

```bash
mvn spring-boot:run
```

The application listens on `http://localhost:8080`. The development database is the H2 file `./data/musecafedb`; on
first start it is filled with a **sample menu** (13 items, one unavailable), only while the menu is empty. Disable
with `--musecafe.sample-data.enabled=false`. To try things without touching `./data`, run the packaged jar on a
throwaway database instead:

```bash
mvn -DskipTests package
```

```bash
java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --spring.datasource.url=jdbc:h2:file:./target/demo/musecafe
```

Check that it is up:

```bash
curl http://localhost:8080/health
```

Open the website at `http://localhost:8080/`; the design-system reference is at `http://localhost:8080/styleguide.html`.

The H2 console is at `http://localhost:8080/h2-console` (JDBC URL `jdbc:h2:file:./data/musecafedb`, user `sa`,
empty password).

## The API in brief

All endpoints are under `/api` and answer `{"data": …}` or `{"error": {"status": n, "message": "…"}}`. Sign in,
then send `Authorization: Bearer <token>`. Money is always a two-decimal string such as `"4.50"`.

| Journey step | Endpoints |
|---|---|
| Login | `POST /api/accounts`, `POST /api/auth/login`, `POST /api/auth/logout`, `GET /api/me` |
| Dashboard | `GET /api/dashboard` |
| Menu | `GET /api/menu` (public) |
| Cart | `GET /api/cart`, `POST /api/cart/items`, `PUT` / `DELETE /api/cart/items/{menuItemId}`, `DELETE /api/cart` |
| Checkout | `POST /api/checkout` (needs an `Idempotency-Key` header), `POST /api/orders/{orderId}/payment` |
| Confirmation and history | `GET /api/orders/{orderId}`, `GET /api/orders` |

Payments are simulated (no real gateway): card token `tok_visa` is approved, `tok_decline` declined, `tok_error`
leaves the outcome unknown; card numbers are always rejected. A complete journey with `curl` is in
[`docs/END-TO-END-TESTING.md`](docs/END-TO-END-TESTING.md).

## Project layout

```
musecafe-prototype/
├── pom.xml                         Maven build (Spring Boot 3.3.5, Java 21)
├── .github/workflows/ci.yml        Node frontend unit tests; mvn clean test on Java 21; fails if tests create ./data;
│                                   manual demonstration-verification job (all browser suites, macOS demo package)
├── docs/                           API reference, frontend integration, testing, milestone notes, placeholders
├── tools/                          run-browser-tests.sh (all browser tests on a throwaway database); mac-demo/
│                                   (double-click macOS demonstration launcher); UML-validation
│                                   scripts (need the D0–D8 PlantUML sources, not in this repository)
└── src/
    ├── main/java/com/musecafe/
    │   ├── MuseCafeApplication.java   Spring Boot entry point
    │   ├── web/                       HTTP adapter: /api/** → RequestRouter; Money JSON
    │   ├── config/                    Spring wiring per module; development sample menu
    │   ├── account/ menu/ cart/ order/ payment/ dashboard/
    │   │                              Customer-journey modules (controller, service, repository, model)
    │   ├── inventory/ loyalty/        J2/J3 modules, not yet persisted (see PLACEHOLDERS.md)
    │   ├── common/ middleware/        Shared types; routing, security, transactions, payment processor, audit
    │   └── health/                    GET /health
    ├── main/resources/                application.properties, schema.sql (all tables, idempotent)
    │   └── static/                    The website: HTML pages, css/, js/ (ES modules), assets/
    ├── test/java/                     Unit, repository, service, concurrency, HTTP, end-to-end and static-site tests
    ├── test/js/                       Node unit tests for the website's modules (API client, auth, redirects, dashboard, menu, cart)
    └── test/browser/                  Playwright browser tests: full journey, site audit, F2–F6 suites (tools/run-browser-tests.sh)
```
