# Batch J2 — FC-01 Account, FC-02 Menu, FC-05 Inventory (31 types)

## Validation (cumulative, 73 types)
| Check | Result |
|---|---|
| `javac -Xlint:all` (JDK 21), 73 source files | 0 errors, 0 warnings |
| `check_java_vs_uml.py` | PASS: 73 compared, 0 errors; 27 INFO (private helpers only) |
| `validate_uml.py`, `check_integration.py`, `check_dependencies.py` | PASS (UML unchanged) |
| J2 behaviour test (in-memory fakes, not shipped) | PASS, 48 checks |
| J1 smoke test re-run | PASS, 22 checks |
| J1 sources compared with the approved J1 archive | identical |
| PlantUML rendering | **not verified** (running the jar was refused in this environment; run `java -jar plantuml.jar -checkonly D0.puml … D8.puml` locally) |

## Implementation decisions (no public API change)
1. `UserAccount.revokeRole` rejects removing an account's last role.
2. `AccountServiceImpl.hasRole` returns `false` for inactive accounts.
3. E-mail addresses are trimmed and lower-cased before lookup and storage.
4. `createStaffAccount` rejects the `CUSTOMER` role.
5. Administrator rights are re-checked from stored state in the service (D2). The last-administrator rule uses `countActiveByRole(ADMINISTRATOR) >= 2` under the PH-09 locking contract.
6. Sessions are invalidated after commit, with one retry (L10).
7. `MenuItem`: the price must be greater than zero, new items are available, and a retired item can never be made available again.
8. Menu and inventory administration roles are checked in the controllers only, because D0 has no edge to account.
9. `InventoryItem`: the initial quantity is recorded as a RECEIPT movement, and `isBelowReorderLevel` is strictly less-than.
10. Adjustments store the signed difference; an adjustment to the current quantity records nothing.
11. `Recipe`: duplicate ingredients are rejected, the last ingredient cannot be removed, and `replaceIngredients` needs a non-empty map.
12. `deductForMenuItem` processes items in ID order and sends no messages. `recordWaste` and `adjustStock` send a best-effort low-stock alert after commit.
13. `InventoryItem`'s constructor adds the initial movement directly instead of calling the overridable `markUpdated()`. This removes a `this-escape` lint warning, and behaviour is unchanged.

## Limitations
See `PLACEHOLDERS.md`: PH-08 to PH-13, L2, L3, L10, and controller-only authorization. In particular, the services cannot run in the application until repository implementations exist (IC1). Atomic rollback of entities already changed in memory depends on PH-03.

## Tool change
`check_java_vs_uml.py` now fails when it finds no compiled UML types. Previously, a failed build showed "PASS, 0 compared".
