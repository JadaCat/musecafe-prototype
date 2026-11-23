package com.musecafe.middleware.transaction;

/**
 * Database transaction contract (UML D1, rules T1–T9).
 * <ol>
 *   <li>T1 Joined calls share one physical transaction.</li>
 *   <li>T2 A participant's commit only decreases the depth.</li>
 *   <li>T3 A participant's rollback marks the transaction rollback-only and decreases the depth.</li>
 *   <li>T4 Only the outermost owner (depth reaches 0) commits or rolls back physically.</li>
 *   <li>T5 On completion the final status is set and the thread binding is removed.</li>
 *   <li>T6 A rollback-only transaction can never commit successfully.</li>
 *   <li>T7 Each begin() is paired with exactly one commit() or one rollback().</li>
 *   <li>T8 Calls on a completed transaction never decrement again.</li>
 *   <li>T9 commit/rollback reject a transaction not bound to the current thread.</li>
 * </ol>
 * No transaction may be active during an external PaymentProcessor call.
 */
public interface TransactionManager {

    /** Joins the active transaction on this thread, or starts a new one as its owner. */
    Transaction begin();

    void commit(Transaction transaction);

    void rollback(Transaction transaction);

    /** @return true if this thread holds an ACTIVE transaction */
    boolean isTransactionActive();

    /**
     * Request-boundary cleanup only: physically rolls back any still-ACTIVE transaction (never commits),
     * marks it ROLLED_BACK and removes the binding; also removes a stale binding.
     *
     * @return true if a rollback was performed
     */
    boolean rollbackActiveTransaction();
}
