package com.musecafe.middleware.transaction;

import com.musecafe.middleware.data.PersistenceException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;

/**
 * Runs repository JDBC work on the connection of the current transaction (IC1).
 * <p>
 * Each call is one {@code begin()} paired with one {@code commit()} or {@code rollback()} (T7):
 * <ul>
 *   <li>Inside a service transaction the work joins it as a participant (T1) and runs on the owner's connection.
 *       A failure marks the owner rollback-only (T3); nothing is committed until the owner commits (T4).</li>
 *   <li>Outside any transaction (for example a read-only service query) the work runs in its own short
 *       transaction, still on a connection obtained through the transaction manager.</li>
 * </ul>
 * This is the only way repositories reach the database, so no statement bypasses transaction coordination.
 */
public class TransactionalJdbcExecutor {

    /** JDBC work on the transaction's connection. Implementations must not close or commit the connection. */
    @FunctionalInterface
    public interface JdbcWork<T> {
        T run(Connection connection) throws SQLException;
    }

    /** H2/SQL:2003 state for a deadlock / serialization failure. */
    private static final String SQLSTATE_DEADLOCK = "40001";
    /** H2 state for a lock timeout. */
    private static final String SQLSTATE_LOCK_TIMEOUT = "HYT00";

    private final JdbcTransactionManager transactionManager;

    public TransactionalJdbcExecutor(JdbcTransactionManager transactionManager) {
        this.transactionManager = Objects.requireNonNull(transactionManager, "transactionManager");
    }

    /** @return true if the caller already holds an active transaction on this thread */
    public boolean isTransactionActive() {
        return transactionManager.isTransactionActive();
    }

    /**
     * @throws PersistenceException for SQL failures (flagged as a concurrency conflict on deadlock or lock timeout)
     * @throws RuntimeException     any unchecked exception thrown by the work, unchanged
     * @throws Error                any error thrown by the work, unchanged (the transaction is rolled back first)
     */
    public <T> T execute(JdbcWork<T> work) {
        Objects.requireNonNull(work, "work");
        Transaction transaction = transactionManager.begin();
        T result;
        try {
            result = work.run(transactionManager.currentConnection());
        } catch (SQLException e) {
            PersistenceException failure = translate(e);
            rollbackKeepingFailure(transaction, failure);
            throw failure;
        } catch (RuntimeException | Error e) {
            // Errors too: otherwise the transaction stays bound to the thread with an open connection, and the next
            // unit of work on this thread would silently join it instead of committing on its own.
            rollbackKeepingFailure(transaction, e);
            throw e;
        }
        transactionManager.commit(transaction);
        return result;
    }

    private void rollbackKeepingFailure(Transaction transaction, Throwable failure) {
        try {
            transactionManager.rollback(transaction);
        } catch (RuntimeException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);          // keep the original failure (R-J2-01)
        }
    }

    static PersistenceException translate(SQLException e) {
        String state = e.getSQLState();
        if (SQLSTATE_DEADLOCK.equals(state) || SQLSTATE_LOCK_TIMEOUT.equals(state)) {
            return new PersistenceException("Concurrent update conflict; the operation was rolled back and may be retried",
                    e, true);
        }
        return new PersistenceException("Database operation failed: " + e.getMessage(), e);
    }
}
