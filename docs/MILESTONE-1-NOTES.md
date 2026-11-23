# Milestone 1 — Database Persistence and Transaction Management

Branch: `phase-1-database-persistence` (from `main` at the Phase 0 scaffold).
Scope: FC-01 User & Account Management persistence, plus the physical side of the custom
transaction manager. **Milestone 2 has not been started.**

## What now works

| Area | Before (Phase 0) | Now |
|---|---|---|
| `JdbcTransactionManager` (PH-01 to PH-03) | Logical T1–T9 rules only; nothing committed or rolled back | The owner `begin()` binds **one** JDBC connection (auto-commit off) to the thread's transaction; participants share it; the owner commits or rolls back at depth 0, then closes it. T1–T9 rules unchanged. |
| `UserAccountRepository` (PH-08 for accounts) | Interface only | `JdbcUserAccountRepository` (plain JDBC) |
| `countActiveByRole` locking (PH-09) | Contract only | Locks the matching account rows `FOR UPDATE` in id order, then counts with a second statement |
| All-or-nothing account writes (PH-11 for accounts) | Logical only | Physical rollback; every find rebuilds the entity from stored state |
| Schema | None | `schema.sql`: `USER_ACCOUNTS`, `CUSTOMER_PROFILES`, `ACCOUNT_ROLES` (idempotent, runs on every start) |
| Spring wiring | No business beans | `config/PersistenceConfiguration` and `config/AccountModuleConfiguration` wire the existing classes with their existing constructors |

## How transactions reach the database

```
AccountServiceImpl.inTransaction ──begin()──▶ JdbcTransactionManager ──getConnection()──▶ DatabaseConnection ──▶ Spring Boot pool (Hikari) ──▶ H2
        │                                        ▲  (one connection per owner transaction, bound to the thread)
        ▼                                        │ currentConnection()
JdbcUserAccountRepository ──execute()──▶ TransactionalJdbcExecutor
```

* `TransactionalJdbcExecutor` is the **only** way a repository reaches the database. Each call is a
  `begin()`/`commit()` pair: inside a service transaction it joins as a participant and uses the owner's
  connection; outside one (read-only queries such as `getAccountSummary`) it runs a short transaction of its own.
  No repository opens or closes a connection itself.
* A failure inside a joined call marks the owner rollback-only (T3), so the owner can never commit partial work (T6).
* Physical commit failure → rollback attempted, status `ROLLED_BACK`, `PersistenceException`.
  Physical rollback failure → status `ROLLED_BACK`, connection discarded (closing never commits), `PersistenceException`.
  `rollbackActiveTransaction()` throws in that case, which `RequestRouter` already reports as "outcome unknown".
* Spring Boot also auto-configures its own `transactionManager` bean (unused). The custom bean is named
  `museCafeTransactionManager` to avoid a name clash.

## Concurrency

* **Last administrator (D2 F4).** `countActiveByRole` first runs
  `SELECT ID … WHERE STATUS='ACTIVE' AND ID IN (…role…) ORDER BY ID FOR UPDATE`, then a separate `SELECT COUNT(*)`.
  A transaction that had to wait for the locks therefore counts the state committed by the one it waited for, so two
  concurrent revocations/deactivations cannot both see "2 administrators".
* **Same-account updates.** Inside a transaction, `findById` / `findByEmail` / `findByCustomerId` lock the account
  row, so two read-modify-save sequences on one account are serialised instead of overwriting each other.
* **Deadlocks.** Two administrators changing each other at the same instant can deadlock; H2 aborts one transaction.
  It surfaces as `PersistenceException` with `isConcurrencyConflict() == true`, everything it did is rolled back, and
  the request can be retried. `LOCK_TIMEOUT=10000` (10 s) is set on the datasource URL.

## Domain-model changes (persistence reconstruction only)

* `BaseEntity(UUID id, LocalDateTime createdAt, LocalDateTime updatedAt)` — keeps the stored `updatedAt`.
* `UserAccount(UUID, email, passwordHash, Set<Role>, AccountStatus, lastLoginAt, createdAt, updatedAt)` — same email
  and at-least-one-role validation as the domain rules.
* `CustomerProfile(UUID, firstName, lastName, phoneNumber, createdAt, updatedAt)` — same name validation.
* `UserAccount.restoreCustomerProfile(CustomerProfile)` — attaches a stored profile without touching `updatedAt`.
* `UserAccount.getPasswordHashForPersistence()` — the repository must write the hash back; the class still has no
  business getter for it and never holds a plaintext password.

No existing constructor, method signature, interface or service class was changed.

## Tests added

| Test | Needs H2 | What it proves |
|---|---|---|
| `UserAccountReconstructionTest` | no | Reconstruction keeps id, timestamps, roles, status, hash; validation still applies |
| `JdbcTransactionManagerTest` | no | Physical begin/commit/rollback, participant sharing, rollback-only, commit/rollback failures, cleanup, executor joining |
| `JdbcUserAccountRepositoryTest` | yes | Round trip incl. nanosecond timestamps, hash-only storage, updates, finders, duplicate e-mail, commit vs rollback, isolation, `FOR UPDATE` wait-then-recount |
| `AccountServicePersistenceTest` | yes | The unchanged `AccountServiceImpl` on the real repository: registration, rollback after a late failure, password change, login recording, last-administrator rule, 5 rounds of two administrators revoking each other with the race window forced open (`PausingRepository`) |
| `PersistenceAcrossRestartTest` | yes (file) | Register through the Spring context, close it, start a new one on the same file: account, profile, UUIDs, timestamps and password all intact |

`PersistenceAcrossRestartTest` writes its database to `target/restart-test-db/` (deleted by `mvn clean`), never to `./data`.

## Verification record

Run in the development sandbox (Java 21.0.13) against **H2 2.2.224 built from its official source tag**, the
version Spring Boot 3.3.5 manages. Maven Central is not reachable there, so JUnit/Spring APIs were replaced by
minimal stand-ins for these runs only (not part of the project).

| Check | Result |
|---|---|
| All 107 main + 7 test sources compile, `-Xlint:all`, no warnings | pass |
| `UserAccountReconstructionTest` (6), `JdbcTransactionManagerTest` (14) | 20 / 20 |
| `JdbcUserAccountRepositoryTest` (11), `AccountServicePersistenceTest` (9) on real H2 | 20 / 20, stable over 4 runs |
| Restart simulation: file database, schema re-run on second start, all objects rebuilt | pass (UUIDs, nanosecond timestamps, hash, profile intact) |
| Mutation: physical commit removed | 4 transaction-manager tests fail |
| Mutation: `FOR UPDATE` removed from `countActiveByRole` | lock-wait test fails |
| Mutation: all row locking removed | lock-wait test and concurrent-revocation test fail ("both revocations succeeded") |
| `PersistenceAcrossRestartTest`, `MuseCafeApplicationTests` (need the Spring Boot runtime) | **not run in the sandbox: run `mvn clean test`** |

Defects found and fixed during verification (all in tests, none in the implementation):
* The concurrency test seeded administrators that held only ADMINISTRATOR, so the separate "at least one role" rule
  rejected both revocations before the last-administrator check: the test passed even with all locking removed.
  Administrators are now seeded with a second role, and the test asserts that exactly one revocation succeeds.
* `PersistenceAcrossRestartTest` set its database URL with `SpringApplicationBuilder.properties(...)`, which
  `application.properties` overrides, so it would have used `./data`. It now passes command-line arguments and
  asserts the URL it actually got.

## Still open (not in Milestone 1)

* Repositories for menu, inventory, payment and loyalty (PH-08 for those modules), audit persistence (PH-05/06),
  mail transport (PH-07).
* HTTP routing of `AccountController` (the `RequestRouter` is not yet exposed through Spring MVC).
* Bootstrapping the first administrator account (no endpoint creates one; tests insert it directly).
