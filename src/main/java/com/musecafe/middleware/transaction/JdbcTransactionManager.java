package com.musecafe.middleware.transaction;

import com.musecafe.middleware.data.DatabaseConnection;
import java.util.Objects;

/**
 * Thread-bound implementation of the T1–T9 contract (UML D1).
 * <p>
 * The ownership, depth, rollback-only and thread-binding logic is complete. The PHYSICAL JDBC
 * begin/commit/rollback steps are PLACEHOLDERS (IC1): binding one JDBC connection to each logical
 * transaction is part of the persistence implementation, which is outside the structural phase.
 * Until it exists, no database work is actually committed or rolled back.
 */
public class JdbcTransactionManager implements TransactionManager {

    private DatabaseConnection databaseConnection;
    private ThreadLocal<Transaction> currentTransaction;

    public JdbcTransactionManager(DatabaseConnection databaseConnection) {
        this.databaseConnection = Objects.requireNonNull(databaseConnection, "databaseConnection");
        this.currentTransaction = new ThreadLocal<>();
    }

    @Override
    public Transaction begin() {
        Transaction active = currentTransaction.get();
        if (active != null && active.isActive()) {
            active.incrementDepth();                    // T1: participant joins
            return active;
        }
        Transaction created = new Transaction();      // owner
        created.incrementDepth();
        currentTransaction.set(created);
        // PLACEHOLDER (IC1): obtain a connection from databaseConnection and disable auto-commit.
        return created;
    }

    @Override
    public void commit(Transaction transaction) {
        Objects.requireNonNull(transaction, "transaction");
        if (!transaction.isActive()) {                                     // T8
            throw new IllegalStateException("Cannot commit a completed transaction: " + transaction.getTransactionId());
        }
        requireBoundToCurrentThread(transaction);                          // T9
        if (transaction.decrementDepth() > 0) {                            // T2
            return;
        }
        if (transaction.isRollbackOnly()) {                                // T6
            // PLACEHOLDER (IC1): physical JDBC rollback.
            transaction.markRolledBack();
            currentTransaction.remove();                                   // T5
            throw new IllegalStateException("Transaction was marked rollback-only and has been rolled back: "
                    + transaction.getTransactionId());
        }
        // PLACEHOLDER (IC1): physical JDBC commit.                         // T4
        transaction.markCommitted();
        currentTransaction.remove();                                       // T5
    }

    @Override
    public void rollback(Transaction transaction) {
        Objects.requireNonNull(transaction, "transaction");
        if (!transaction.isActive()) {                                     // T8: no second decrement
            return;
        }
        requireBoundToCurrentThread(transaction);                          // T9
        if (transaction.decrementDepth() > 0) {                            // T3
            transaction.markRollbackOnly();
            return;
        }
        // PLACEHOLDER (IC1): physical JDBC rollback.                       // T4
        transaction.markRolledBack();
        currentTransaction.remove();                                       // T5
    }

    @Override
    public boolean isTransactionActive() {
        Transaction active = currentTransaction.get();
        return active != null && active.isActive();
    }

    @Override
    public boolean rollbackActiveTransaction() {
        Transaction bound = currentTransaction.get();
        currentTransaction.remove();                    // binding removed even if the rollback below fails
        if (bound == null || !bound.isActive()) {
            return false;                               // nothing active (stale binding cleared)
        }
        // PLACEHOLDER (IC1): physical JDBC rollback, regardless of depth. Never a commit.
        bound.markRolledBack();
        return true;
    }

    private void requireBoundToCurrentThread(Transaction transaction) {
        if (currentTransaction.get() != transaction) {
            throw new IllegalStateException("Transaction " + transaction.getTransactionId()
                    + " is not bound to the current thread");
        }
    }
}
