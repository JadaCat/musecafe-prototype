# Batch J3 — FC-04 Payment (14 types), FC-08 Loyalty (13 types)

## Validation (cumulative, 100 types)
| Check | Result |
|---|---|
| `javac -Xlint:all` (JDK 21), 100 source files | 0 errors, 0 warnings |
| `check_java_vs_uml.py` | PASS: 100 compared, 0 errors; 39 INFO (private helpers and constants only, 12 new in J3) |
| `validate_uml.py`, `check_integration.py`, `check_dependencies.py` | PASS (UML unchanged) |
| J1 smoke test (regression) | PASS, 22 checks |
| J2 behaviour test (regression) | PASS, 48 checks |
| J3 behaviour test (in-memory fakes, not shipped) | PASS, 75 checks |
| Test sensitivity | Two deliberate breakages on a temporary copy were both caught: a processor call inside a transaction, and pending refunds left out of the refundable balance |
| J1 sources vs approved J1 archive | identical (42 files) |
| J2 sources vs approved J2 archive | 3 files changed, private `inTransaction` body only (R-J2-01, below) |
| PlantUML rendering | not verified (running the jar is refused in this environment) |

## Follow-up recommendations
- **R-J2-01:** every service `inTransaction` helper (Account, Menu, Inventory, Payment, Loyalty) now keeps the original failure when rollback also fails, attaching the rollback failure as a suppressed exception. Only the private helper body changed; no signatures changed. Tested with a transaction manager whose rollback throws. The J1 `RequestRouter` already reports a failed cleanup separately (D1-C1) and was not changed.
- **R-J2-02:** PLACEHOLDERS.md now has a table that separates what is enforced logically in Java from what needs database locks, conditional updates and unique indexes (PH-14, PH-16). No database guarantee is claimed as operational.

## Implementation decisions (no public API change)
**Payment**
1. The card flow follows the D4 note:
   - Reject the call if a transaction is active.
   - Tx-A saves the payment as PENDING and commits.
   - `authorize` is called with no transaction; the payment ID is the idempotency key.
   - Tx-B reloads the payment and records the outcome only if it is still PENDING, so a concurrent manual resolution is never overwritten.
2. If the processor throws, the payment stays PENDING and is returned as pending (outcome unknown). If recording the outcome fails, the exception propagates and the processor reference is logged for manual resolution.
3. Payments, refunds and card tokens must be non-zero or non-blank. These are validated before any record is created.
4. `confirmCounterPayment` checks:
   - the payment belongs to the payable;
   - it is a counter payment;
   - a repeat on an already successful payment returns the existing result;
   - a voided payment is rejected (409).
5. `cancelPendingPayment` voids COUNTER payments only. A repeat on a voided payment is a no-op; a PENDING CARD payment is rejected.
6. `resolvePendingCardPayment`: a repeat with the same outcome returns the current result; a conflicting outcome is rejected.
7. Refunds:
   - The refundable balance subtracts PROCESSED and REQUESTED refunds.
   - Card refunds call the processor with no transaction, keyed by the refund ID; a repeat on a PROCESSED refund returns PROCESSED without calling the processor again.
   - A declined processor refund stays REQUESTED.
   - Counter refunds are recorded directly.
   - Rejected refunds return their amount to the balance.
8. Status rules: historical success (`completedAt`) never changes after refunds. Status moves COMPLETED → PARTIALLY_REFUNDED → REFUNDED.
9. `getRevenueSummary` metrics (period [from, to+1)):

   | Metric | Meaning |
   |---|---|
   | `grossCollected[.<PayableType>]` | Payments by `completedAt`, refunded ones included |
   | `refundsProcessed[.<PayableType>]` | Processed refunds by `processedAt` |
   | `netCollected` | Gross minus refunds |
   | `paymentCount[.<method>]`, `refundCount` | Counts |

   Failed, voided and pending payments are never counted.
10. Receipt numbers use the format `MC-yyyyMMdd-XXXXXXXX`; uniqueness is a database contract.
11. Controller authorization:
    - BARISTA or MANAGER: receipt, paymentHistory, cancelPending.
    - MANAGER: refunds and pending resolution.
    - The controller is staff-only, because it cannot check ownership of the payable.

**Loyalty**
12. Tier thresholds are 0 / 1000 / 5000. `forPoints` returns BRONZE for zero or negative points.
13. `earnPoints` is idempotent per reference, even after a reversal. A reversed award is never re-activated, and `awardPoints` then returns 0.
14. Points = floor(amount × 10). An amount worth 0 points writes no entry.
15. `redeemReward`:
    - An active redemption for the same order and reward is returned with its stored discount, even if the reward has since been deactivated.
    - A different reward for the same order is rejected.
    - A new redemption needs an active, affordable reward and a discount above zero.
16. `reverseForReference` reverses the active REDEEM and the active EARN for the reference. It is idempotent, does nothing when the customer is not enrolled, and an EARN reversal may make the balance negative and lower the tier.
17. `enrollCustomer` returns the existing account ID. A new enrolment needs an active customer.
18. Reward administration re-checks MANAGER from stored state and is audited.
19. `getLoyaltySummary` reports period activity, including EARN and REDEEM reversals separately. It also reports the current state with a `current.` prefix: enrolled accounts, outstanding points, negative balances and tier counts.
20. Controller authorization:
    - enroll and balance need staff.
    - rewards: any signed-in user can list them; staff get the redeemable flags.
    - createReward and deactivateReward need MANAGER.
    - See OI-J3-01 below.

## Open issue for review
**OI-J3-01:** `LoyaltyController` has no way to map a session to a customer ID with the frozen constructor, so it cannot check that a CUSTOMER is asking about their own loyalty account. I chose the secure option: customer-specific loyalty actions are staff-only. If self-service is required, the UML needs an approved change, for example injecting `AccountService` into `LoyaltyController`, or adding a customer ID to `Session` / `AuthenticatedPrincipal`. The same question will come up for customer actions in J4 (for example `OrderController.createOrder`).

## Limitations
See PLACEHOLDERS.md: PH-08, PH-11, PH-14 to PH-17, unresolved card payments, declined card refunds, and rejection reasons kept only in the audit log.
