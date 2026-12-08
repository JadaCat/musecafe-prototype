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
| `RequestRouterTest` | yes (memory) | Request-boundary cleanup: a leaked transaction is rolled back (never committed) after a normal response, a `RuntimeException` (500) or an `Error` (propagated after cleanup) |
| `MuseCafeApplicationTests` | yes (memory) | The Spring context loads with the persistence wiring, on an in-memory database, with the custom transaction manager |

**Test database isolation.** Automated tests never use the developer database `./data/musecafedb`.
`src/test/resources/config/application.properties` (test class path only, loaded after the main
`application.properties`) gives every Spring context started by a test its own in-memory H2 database
(`jdbc:h2:mem:musecafe-test-<random uuid>`); `schema.sql` still runs against it. The repository and service tests
use `support/TestDatabase` (a private in-memory database each). `PersistenceAcrossRestartTest` needs a file, so it
passes its own URL under `target/restart-test-db/` (deleted by `mvn clean`) as a command-line argument.
The CI workflow fails if a test run creates `./data`.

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
| `PersistenceAcrossRestartTest`, `MuseCafeApplicationTests` (need the Spring Boot runtime) | not run in that sandbox; **both pass under `mvn clean test` in GitHub Actions** (see below) |

### Full `mvn clean test` in GitHub Actions (Java 21)

Workflow `.github/workflows/ci.yml`: `ubuntu-latest`, Temurin Java 21.0.13, real Maven Central dependencies (no
stand-ins), `mvn -B clean test`.

| Run | Commit | Tests | Result |
|---|---|---|---|
| #1 (`claude/stoic-pasteur-lxowvd`) | `7706a45` | 42 run, 0 failures, 0 errors, 0 skipped | BUILD SUCCESS |
| #2 (`phase-1-database-persistence`) | `7706a45` | 42 run, 0 failures, 0 errors, 0 skipped | BUILD SUCCESS |
| #3 (`phase-1-database-persistence`, after review fixes) | `0e9d31f` | 44 run (42 + 2 new regression tests), 0 failures, 0 errors, 0 skipped; `./data` not created | BUILD SUCCESS |
| #5 (`phase-1-database-persistence`, after the J3 `Error`-handling fixes) | `b9d0738` | 49 run (44 + 1 service and 4 router tests), 0 failures, 0 errors, 0 skipped; `./data` not created | BUILD SUCCESS |

The 42 tests of runs #1 and #2 are all six original test classes, **including the Spring Boot tests
`PersistenceAcrossRestartTest` and `MuseCafeApplicationTests`**: `JdbcTransactionManagerTest` (14),
`JdbcUserAccountRepositoryTest` (11), `AccountServicePersistenceTest` (9), `UserAccountReconstructionTest` (6),
`PersistenceAcrossRestartTest` (1), `MuseCafeApplicationTests` (1). The same suite also passed three consecutive
local runs on Java 21.0.13 / Maven 3.9.11.

### Independent code review corrections

| Finding | Outcome |
|---|---|
| `MuseCafeApplicationTests` used the developer database `./data/musecafedb` | **Fixed** (`88e80d2`): isolated in-memory test database, asserted by the test and checked by CI (see *Test database isolation*). Verified locally: with `./data/musecafedb` present its SHA-256, size and modification time are unchanged by `mvn clean test`; with it absent, `./data` is not created. |
| `JdbcUserAccountRepository.save()` never deletes a stored customer profile | **No change needed.** The domain model does not support removing a profile: `UserAccount.customerProfile` is only ever set, by `attachCustomerProfile` (registration) or `restoreCustomerProfile` (reconstruction), and both refuse if a profile is already attached. No method of `UserAccount` and no `AccountService` operation clears it, and deactivation keeps it (the profile id is the `customerId` other modules hold). An account that had a profile therefore always saves with that same profile, so the update/insert in `saveProfile` is complete. Adding a delete would be functionality the design does not have. |
| `JdbcTransactionManager` leaks, commit/rollback, nesting | Manager: no defect found (owner/participant depth, rollback-only at owner commit, commit-failure rollback, rollback-failure discard, begin failure, stale bindings and request cleanup are each covered by an existing test, and every completion path unbinds and closes the connection). **Defect fixed in `TransactionalJdbcExecutor`** (`0e9d31f`): it rolled back only on `RuntimeException`. An `Error` from JDBC work left the executor's own transaction bound to the thread with an open connection, so the next unit of work on that thread joined it and its commit never reached the database; inside a caller's transaction the owner was not marked rollback-only. It now rolls back on `RuntimeException` and `Error`. Two regression tests in `JdbcTransactionManagerTest` failed before the fix and pass after it. |

### Approved follow-up: `Error` handling at the J3 transaction boundaries

Narrowly scoped changes to two J3 classes were approved after the review. Each defect was first reproduced by a
regression test that failed before the fix.

| Defect | Reproduction | Fix |
|---|---|---|
| `AccountServiceImpl.inTransaction` rolled back only on `RuntimeException`. An `Error` thrown inside a service transaction (the test makes the audit logger throw `StackOverflowError` after the account, roles and profile were written) left the owner transaction bound to the thread with its uncommitted writes. The next service call on that thread joined it as a participant: `registerCustomer` returned an account id as if it had succeeded, but its commit only decremented the depth and **nothing was ever written to the database**. | `AccountServicePersistenceTest.errorInsideAServiceTransactionRollsBackAndTheNextCallOnTheThreadCommits` | Catch `RuntimeException \| Error`: roll back, keep any rollback failure as suppressed, rethrow the original. |
| `RequestRouter.dispatch` ran its request-boundary cleanup only after a normal return or a `RuntimeException`. An `Error` escaping a controller skipped `rollbackActiveTransaction()`, so a leaked transaction (its writes and row locks) stayed bound to the worker thread for the next request. | `RequestRouterTest.errorEscapingTheControllerPropagatesAfterTheLeakedTransactionIsRolledBack`, `cleanupFailureDuringAnErrorIsAttachedToTheErrorAsSuppressed` | On an `Error`, run the same cleanup (never a commit), attach a cleanup failure to the Error as suppressed, and rethrow the original Error. |

Interfaces and intended behaviour are unchanged: a `RuntimeException` from a controller is still answered with a
500 (and "changes were rolled back" when a leak was cleaned up), normal responses pass through unchanged, and an
`Error` is not turned into a response; it propagates to the caller after cleanup. Both behaviours are pinned by
`RequestRouterTest`.

Still open (not running code, not changed): `MenuServiceImpl`, `InventoryServiceImpl`, `PaymentServiceImpl` and
`LoyaltyServiceImpl` contain the same `RuntimeException`-only `inTransaction` helper. None of them can run yet,
because their repositories do not exist (PH-08); the same one-line fix should be applied when each module gets
its repository.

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
