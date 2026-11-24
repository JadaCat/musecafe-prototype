# Muse Café Prototype — Deliverable 5 (Phase 0 Scaffold)

CEN 4021 Software Engineering II — Muse Café: Café and Creative Workspace Management System.

This is the Phase 0 project scaffold: a Spring Boot / Maven project wrapped around the
existing, unmodified Java business logic from the J1–J3 source batches (100 classes —
`common`, `middleware`, `account`, `menu`, `inventory`, `payment`, `loyalty`). Phase 0
adds only a Maven build, a Spring Boot entry point, an H2 database configuration, and a
`/health` liveness endpoint. **No business HTTP endpoints, persistence, or the Order/Cart
module exist yet** — those are later phases per the approved development roadmap.

The project was first built in a cloud sandbox without access to Maven Central, which is why
this README walks through a local setup. Compilation and the full automated test suite
(`mvn clean test`, Java 21) have since been verified: GitHub Actions runs them on every push
(`.github/workflows/ci.yml`; results in [`docs/MILESTONE-1-NOTES.md`](docs/MILESTONE-1-NOTES.md)).
Starting the application and the manual `/health` and H2 console checks below are still meant
to be run on your own machine.

## Milestone 1 status (Phase 1 — database persistence)

Accounts, customer profiles and roles are now stored in H2 through a plain-JDBC
`JdbcUserAccountRepository`, and the custom `JdbcTransactionManager` really commits and rolls back.
Details, design and test list: [`docs/MILESTONE-1-NOTES.md`](docs/MILESTONE-1-NOTES.md).

Quick verification from the project root:

```bash
mvn clean test
```

Expected: `BUILD SUCCESS` with 39 test classes. Tests run against private in-memory (or `target/`)
H2 databases and never touch the development database in `./data`. `PersistenceAcrossRestartTest` registers an account,
shuts the application down, starts it again on the same database file and checks the account is
still there. Tables can be inspected in the H2 console (`/h2-console`, JDBC URL
`jdbc:h2:file:./data/musecafedb`): `USER_ACCOUNTS`, `CUSTOMER_PROFILES`, `ACCOUNT_ROLES`.

## Milestone 2 status (backend for the customer journey)

Work happens on branch `phase-2-backend`; phase-by-phase notes are in
[`docs/MILESTONE-2-NOTES.md`](docs/MILESTONE-2-NOTES.md). P1 adds a JSON API under `/api` in front of
the existing `RequestRouter`. Send the token from login as `Authorization: Bearer <token>`.

```bash
curl -X POST localhost:8080/api/accounts -H 'Content-Type: application/json' \
  -d '{"email":"ada@example.com","password":"Pass-1234","firstName":"Ada","lastName":"Lovelace"}'
```

```bash
curl -X POST localhost:8080/api/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"ada@example.com","password":"Pass-1234"}'
```

```bash
curl localhost:8080/api/me -H 'Authorization: Bearer <token>'
```

P2 adds the public menu. On first start the development database is filled with a sample menu
(`musecafe.sample-data.enabled`; automated tests never load it). Prices are exact strings such as `"4.50"`.

```bash
curl localhost:8080/api/menu
```

P3 adds the signed-in customer's cart (`GET /api/cart`, `POST /api/cart/items`,
`PUT|DELETE /api/cart/items/{menuItemId}`, `DELETE /api/cart`), always for the customer of the session:

```bash
curl -X POST localhost:8080/api/cart/items -H 'Authorization: Bearer <token>' \
  -H 'Content-Type: application/json' -d '{"menuItemId":"<id from /api/menu>","quantity":2}'
```

Responses are `{"data": ...}` on success and `{"error": {"status": n, "message": "..."}}` on failure
(401 when not signed in, 403 when signed in without permission).

P5 adds checkout and orders. Checkout needs an `Idempotency-Key` header (repeat it to retry
safely) and a simulated card token: `tok_visa` (approved), `tok_decline` (declined),
`tok_error` (unknown outcome). Card numbers are always rejected.

```bash
curl -X POST localhost:8080/api/checkout -H 'Authorization: Bearer <token>' \
  -H 'Idempotency-Key: checkout-001' -H 'Content-Type: application/json' -d '{"cardToken":"tok_visa"}'
```

```bash
curl localhost:8080/api/orders -H 'Authorization: Bearer <token>'
```

P6 adds the customer dashboard: account, cart summary and the five most recent orders.

```bash
curl localhost:8080/api/dashboard -H 'Authorization: Bearer <token>'
```

## 1. Install or verify Java 21

Check what you already have:

```bash
java -version
```

You need `21.x`. If you don't have it, the simplest route on macOS is Homebrew:

```bash
brew install openjdk@21

# Make this shell session use it (Homebrew installs it unlinked by default):
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
export PATH="$JAVA_HOME/bin:$PATH"

# Confirm:
java -version
```

If you use `sdkman` instead:

```bash
sdk install java 21.0.5-tem
sdk use java 21.0.5-tem
java -version
```

## 2. Install or verify Maven

```bash
mvn -version
```

If it's missing:

```bash
brew install maven
mvn -version
```

`mvn -version` should report Maven 3.9+ and show it's using the Java 21 you just set up.

## 3. Unzip and build

```bash
unzip musecafe-prototype.zip
cd musecafe-prototype
mvn clean test
```

**Expected result:** `BUILD SUCCESS`, including the `MuseCafeApplicationTests` context-load
test passing. If this fails, copy the full error output — that's exactly what we need to
diagnose next, rather than guessing.

## 4. Run the application

```bash
mvn spring-boot:run
```

Wait for a line like `Started MuseCafeApplication in X.XXX seconds`. Leave this running in
its own terminal tab.

## 5. Test the `/health` endpoint

In a second terminal tab:

```bash
curl -i http://localhost:8080/health
```

**Expected result:**

```
HTTP/1.1 200
Content-Type: application/json

{"status":"UP","application":"musecafe-prototype","phase":"Phase 0 - project scaffold","timestamp":"..."}
```

A `200` status with that JSON body means the Spring Boot application started correctly and
is serving real HTTP requests.

## 6. Confirm H2 initializes correctly

Two ways to check, while the app from step 4 is still running:

**A. File check** — in a third terminal tab, from the project root:

```bash
ls -la data/
```

You should see `musecafedb.mv.db` (and possibly a `.trace.db` file). Its existence means H2
successfully created a file-backed database on startup. No business tables exist in it yet
(Phase 0 intentionally creates none) — this only confirms the datasource itself initialized.

**B. H2 web console** — open a browser to:

```
http://localhost:8080/h2-console
```

Use:
- JDBC URL: `jdbc:h2:file:./data/musecafedb`
- User Name: `sa`
- Password: *(leave blank)*

Click **Connect**. A successful connection (even to an empty schema) confirms H2 is live.

## 7. Stopping the application

`Ctrl+C` in the terminal running `mvn spring-boot:run`.

## What to report back

For each of the three checks above (build, `/health`, H2), please note whether it matched
the expected result or not, and paste the actual output if anything differs — especially
any error text. That's what determines whether Phase 1 (persistence) can begin.

## Project layout

```
musecafe-prototype/
├── pom.xml                      Maven build (Spring Boot 3.3.5, Java 21)
├── .gitignore
├── docs/                        Developer notes carried over from the J1–J3 batches
├── tools/                       UML-validation scripts carried over for reference (not used by the build)
└── src/
    ├── main/java/com/musecafe/
    │   ├── MuseCafeApplication.java      Spring Boot entry point
    │   ├── health/HealthController.java  GET /health
    │   ├── common/, middleware/, account/, menu/, inventory/, payment/, loyalty/
    │                                      Existing Java business logic, unmodified
    ├── main/resources/application.properties
    ├── main/resources/schema.sql        Account tables (Milestone 1)
    └── test/java/com/musecafe/          Context, transaction, repository, service and restart tests
```

Git history is included (`.git/`) so the existing commit history (init → three scaffold
commits → merge into `main`) is preserved when you continue the feature-branch workflow for
later phases, per the Development Principle to maintain an authentic version-control
history rather than starting over.
