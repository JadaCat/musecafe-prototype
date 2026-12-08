# Muse Café — Placeholder Register (structural implementation, v4.9)

> **Milestone 1 update:** PH-01, PH-02, PH-03 and PH-09 are resolved, PH-08 is resolved for `UserAccountRepository`
> only, and PH-11 no longer applies to account writes. See `MILESTONE-1-NOTES.md`.
>
> **Milestone 2 update:** PH-08 is also resolved for `MenuCategoryRepository`, `MenuItemRepository` and
> `PaymentRepository`; PH-14 is resolved (database-enforced, see `MILESTONE-2-NOTES.md` P4 and the P3 correction);
> PH-11 no longer applies to menu, payment, cart or order writes. New in Milestone 2 and fully persisted (no
> placeholders): carts and orders. OI-J3-01 is resolved for the new customer-facing controllers (cart, orders,
> dashboard) through `CustomerIdentity`; `LoyaltyController` is unchanged.
>
> **Still open after Milestone 2:** PH-05/PH-06 (audit is logged, not stored), PH-07 (mail is logged, not sent),
> PH-08 for inventory (PH-10, PH-12) and loyalty (PH-16, PH-17), PH-13, PH-15 (revenue refunds filtered in memory),
> and no HTTP routes for staff functions (menu, payment and account administration, pending-payment resolution).

Every placeholder is marked `PLACEHOLDER` in the source. None of them is functionality that has been completed.
IC1 = repository and persistence implementations are outside the structural phase (Decision 1).

| ID | Type / member | Behaviour in the structural phase | Needed for full operation |
|----|---------------|-----------------------------------|---------------------------|
| PH-01 | `JdbcTransactionManager.begin` | **RESOLVED in Milestone 1:** the owner binds one JDBC connection with `setAutoCommit(false)`; participants share it | — |
| PH-02 | `JdbcTransactionManager.commit` | **RESOLVED in Milestone 1:** `Connection.commit()` at depth 0; a failed commit is rolled back and reported | — |
| PH-03 | `JdbcTransactionManager.rollback` / `rollbackActiveTransaction` | **RESOLVED in Milestone 1:** `Connection.rollback()`; the connection is discarded and a `PersistenceException` thrown if the rollback fails | — |
| PH-04 | `DatabaseConnection.close` | No-op. Since Milestone 1 the application passes in the Spring Boot pool, which Spring closes on shutdown | — (pool owned by Spring Boot) |
| PH-05 | `DefaultAuditLogger.record` | Writes the entry to the JDK log; **not persisted** | Insert into the audit table |
| PH-06 | `DefaultAuditLogger.findByTarget` | Throws `UnsupportedOperationException` | Query the audit table |
| PH-07 | `EmailMessageService.send` | Logs the message and returns `false` (not delivered) | Mail transport |

## Not placeholders (complete for their approved scope)
- `StubCardPaymentProcessor` — a simulated processor is the approved scope (no real gateway). Its idempotency records are in memory and are lost on restart.
- `SessionManager` — in-memory sessions are the approved design (sessions are not shared between instances).
- `DefaultPasswordHasher` — PBKDF2-HMAC-SHA256 from the JDK (the algorithm was left open in the UML).

## Batch J2 — repository-dependent services (FC-01, FC-02, FC-05)

| ID | Type / member | Behaviour in the structural phase | Needed for full operation |
|----|---------------|-----------------------------------|---------------------------|
| PH-08 | `UserAccountRepository` (**RESOLVED in Milestone 1:** `JdbcUserAccountRepository`), `MenuCategoryRepository`, `MenuItemRepository` (**RESOLVED in Milestone 2 P2:** `JdbcMenuCategoryRepository`, `JdbcMenuItemRepository`), `InventoryItemRepository`, `RecipeRepository`, `SupplierRepository`; from J3 also `PaymentRepository` (**RESOLVED in Milestone 2 P4:** `JdbcPaymentRepository`), `LoyaltyAccountRepository`, `RewardRepository` | **Interfaces only (IC1).** No implementation is shipped, so `AccountServiceImpl`, `AccountCredentialVerifier`, `MenuServiceImpl`, `InventoryServiceImpl`, `PaymentServiceImpl` and `LoyaltyServiceImpl` cannot run in the application until one exists. Their logic was exercised only against in-memory test fakes that are not shipped. | JDBC repositories that meet the Javadoc contracts below |
| PH-09 | `UserAccountRepository.countActiveByRole` | **RESOLVED in Milestone 1:** `JdbcUserAccountRepository` locks the rows `FOR UPDATE` (id order) and then counts in a separate statement | — |
| PH-10 | `InventoryItemRepository.findAllByIds` / `save` | Contract only: lock the rows in ID order (S4/S5), store new movements append-only, enforce a unique (item, reference) for consumptions and `quantity_on_hand >= 0` (S1–S6) | Locking query, append-only insert, constraints |
| PH-11 | All-or-nothing writes (order-completion deduction, recipe replacement, role changes) | The service begins/commits/rolls back correctly and a failing joined line marks the owner rollback-only (tested). **Entities already changed in memory are not reverted**; only the physical rollback (PH-03) would discard them. | PH-01 to PH-03 plus a repository that reloads state per transaction |
| PH-12 | `InventoryServiceImpl.getStockSummary` | Works over `findAll()` and filters movements in memory (risk K4; proposal P1 not approved) | Optional date-range query if P1 is approved later |
| PH-13 | Low-stock alerts and session invalidation after commit | Implemented, but delivery goes through PH-07 (logs, returns `false`) | Mail transport |

## Known limitations carried by J2 (not placeholders)
- **L2:** low stock caused by order deductions is visible only by pulling `getLowStockItems()`; deductions never send messages (N1).
- **L3:** the menu-item existence check for recipes is in `InventoryController` only (predicate wired to `MenuService.getMenuItemSummary`); internal callers of `defineRecipe` are not checked.
- **Controller-only authorization:** menu and inventory administration roles are checked only in `MenuController` and `InventoryController`, because D0 has no menu → account or inventory → account edge. Account administration is re-checked in the service from stored state (D2).
- **L10:** session invalidation runs after commit with one retry; a second failure is audited and the old sessions expire on their timeout.

## Batch J3 — payment (FC-04) and loyalty (FC-08)

| ID | Type / member | Behaviour in the structural phase | Needed for full operation |
|----|---------------|-----------------------------------|---------------------------|
| PH-14 | `PaymentRepository` contract | **RESOLVED in Milestone 2 P4:** `JdbcPaymentRepository` implements every rule below and the database enforces the uniqueness rules (see MILESTONE-2-NOTES.md). Original note — contract only (Javadoc): `findById` locks the payment row; changes out of PENDING are conditional (`WHERE status = 'PENDING'`, "0 rows → reload"); partial unique indexes allow one open and one historically successful payment per payable; unique receipt number; refunds insert-if-absent and move to PROCESSED only from REQUESTED. The service performs the same checks logically (`ensureNoOpenOrSuccessfulPayment`, `belongsTo`, reload before recording the processor outcome), but **two concurrent requests can both pass them until the database enforces the constraints.** | Locking queries, conditional updates, partial unique indexes |
| PH-15 | `PaymentServiceImpl.getRevenueSummary` | Gross uses `findCompletedBetween`; refunds by `processedAt` use `findAll()` and are filtered in memory | Optional refund date-range query |
| PH-16 | `LoyaltyAccountRepository` contract | Contract only (Javadoc): `findByCustomerId` locks the account row; REDEEM insert conditional on the balance; unique EARN per reference; unique `reversed_transaction_id`; `redemption_seq` unique index for REDEEM. The ledger rules (one active redemption per reference, EARN idempotency, no overdraw) are enforced in `LoyaltyAccount` **for a single caller only**; concurrent protection needs the database. | Locking query, conditional insert, unique indexes |
| PH-17 | `LoyaltyServiceImpl.getLoyaltySummary` | Reads all accounts with `findAll()` and filters ledger entries in memory | Optional date-range query |

PH-11 (in-memory entities are not reverted by a logical rollback) and PH-13 (messages go through the logging-only mail service) also apply to J3. J3 sends no messages.

## Logical behaviour vs database guarantees (R-J2-02)
| Guarantee | Implemented and tested in Java (single caller, in memory) | Needs physical persistence (not operational) |
|---|---|---|
| Transaction joining, rollback-only, owner commit (T1–T9) | Yes (J1) | Physical commit/rollback (PH-01 to PH-03) |
| No processor call inside a transaction | Yes: rejected if a transaction is active; verified by a test spy | — |
| One open / one successful payment per payable | Checked before insert | **Enforced since Milestone 2 P4:** at most one active (pending or ever successful) payment per payable, a unique constraint on a generated column (`UK_PAYMENTS_ONE_ACTIVE_PER_PAYABLE`, corrected in P3) |
| Counter confirmation and processor outcome never overwrite a stored result | Reload and status check | **Enforced since P4:** row lock plus conditional save in `JdbcPaymentRepository` (`PaymentConflictException`) |
| Refund total ≤ amount | Checked, including REQUESTED refunds | **Enforced since P4:** payment row lock (`findById ... FOR UPDATE`) |
| Processor idempotency by payment ID / refund ID | Yes, in the stub (in memory) | Real gateway idempotency keys |
| One active redemption per order; EARN once per order; no overdraw | Yes, in `LoyaltyAccount` | Row lock, conditional REDEEM, unique indexes (PH-16) |
| All-or-nothing across modules | Rollback-only signalling tested | Physical rollback; entities not reverted in memory (PH-11) |

## Known limitations carried by J3 (not placeholders)
- **OI-J3-01 (open issue for review):** `LoyaltyController` cannot map the session's account to a customer ID (its frozen constructor has no account service, and the session holds no customer ID). Customer self-service (enrol, balance, redeemable flags) is therefore staff-only. Fixing it needs an approved UML change: for example, inject `AccountService` into the controller, or add a customer ID to `Session` / `AuthenticatedPrincipal`.
- **Unresolved card payments:** if the processor call fails or its outcome cannot be recorded, the payment stays PENDING. `PaymentProcessor` has no status query, so recovery is manual: a manager uses `findStalePendingCardPayments` and `resolvePendingCardPayment` with the outcome confirmed at the processor. The processor reference is written to the log when recording fails.
- **Declined card refund:** the refund stays REQUESTED. The processor replays the same declined response for the same refund ID, so a manager rejects it and, if needed, requests a new refund.
- **Rejection reasons** for refunds are kept only in the audit log (the UML `Refund` has no field for them).
- **Payment and loyalty staff roles** are checked in the controllers (payment has no account dependency). Loyalty reward administration is also re-checked in the service from stored state.
