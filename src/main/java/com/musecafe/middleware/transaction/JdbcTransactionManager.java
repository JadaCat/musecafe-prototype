package com.musecafe.middleware.transaction;

import com.musecafe.middleware.data.DatabaseConnection;
import com.musecafe.middleware.data.PersistenceException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Thread-bound implementation of the T1–T9 contract (UML D1).
 * <p>
 * The outermost {@link #begin()} on a thread (the owner) obtains ONE JDBC connection from the
 * {@link DatabaseConnection}, disables auto-commit and binds it to the logical transaction. Participants that join
 * (T1) share that connection through {@link #currentConnection()}. Only when the depth returns to zero is the
 * connection physically committed or rolled back (T4); it is then closed and the binding removed (T5).
 * Repositories must obtain connections only through {@link #currentConnection()} so that no statement bypasses
 * the transaction (resolves PH-01 to PH-03).
 * <p>
 * Physical failures: if the commit fails, a rollback is attempted, the transaction is marked ROLLED_BACK and a
 * {@link PersistenceException} is thrown. If a physical rollback fails, the transaction is still completed as
 * ROLLED_BACK, the connection is discarded (closing an uncommitted connection never commits it) and a
 * {@link PersistenceException} reports that the outcome is unknown.
 */
public class JdbcTransactionManager implements TransactionManager {

    private static final Logger LOGGER = Logger.getLogger(JdbcTransactionManager.class.getName());

    private DatabaseConnection databaseConnection;
    private ThreadLocal<Transaction> currentTransaction;
    private ThreadLocal<Connection> boundConnection;

    public JdbcTransactionManager(DatabaseConnection databaseConnection) {
        this.databaseConnection = Objects.requireNonNull(databaseConnection, "databaseConnection");
        this.currentTransaction = new ThreadLocal<>();
        this.boundConnection = new ThreadLocal<>();
    }

    @Override
    public Transaction begin() {
        Transaction active = currentTransaction.get();
        if (active != null && active.isActive()) {
            active.incrementDepth();                    // T1: participant joins
            return active;
        }
        releaseStaleConnection();                       // a stale binding never carries over
        Connection connection = openTransactionalConnection();
        Transaction created = new Transaction();      // owner
        created.incrementDepth();
        currentTransaction.set(created);
        boundConnection.set(connection);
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
        Connection connection = boundConnection.get();
        if (transaction.isRollbackOnly()) {                                // T6
            SQLException rollbackFailure = physicalRollback(connection);
            complete(transaction, connection);                             // T5
            IllegalStateException failure = new IllegalStateException(
                    "Transaction was marked rollback-only and has been rolled back: " + transaction.getTransactionId());
            if (rollbackFailure != null) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        }
        try {
            connection.commit();                                           // T4
        } catch (SQLException commitFailure) {
            PersistenceException failure = new PersistenceException(
                    "Physical commit failed; transaction rolled back: " + transaction.getTransactionId(), commitFailure);
            SQLException rollbackFailure = physicalRollback(connection);
            if (rollbackFailure != null) {
                failure.addSuppressed(rollbackFailure);
            }
            complete(transaction, connection);
            throw failure;
        }
        transaction.markCommitted();
        unbindAndClose(connection);                                        // T5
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
        Connection connection = boundConnection.get();
        SQLException rollbackFailure = physicalRollback(connection);       // T4
        complete(transaction, connection);                                 // T5
        if (rollbackFailure != null) {
            throw new PersistenceException("Physical rollback failed; connection discarded, outcome unknown: "
                    + transaction.getTransactionId(), rollbackFailure);
        }
    }

    @Override
    public boolean isTransactionActive() {
        Transaction active = currentTransaction.get();
        return active != null && active.isActive();
    }

    @Override
    public boolean rollbackActiveTransaction() {
        Transaction bound = currentTransaction.get();
        Connection connection = boundConnection.get();
        currentTransaction.remove();                    // binding removed even if the rollback below fails
        boundConnection.remove();
        if (bound == null || !bound.isActive()) {
            closeQuietly(connection);                   // nothing active (stale binding cleared)
            return false;
        }
        SQLException rollbackFailure = physicalRollback(connection);   // regardless of depth; never a commit
        bound.markRolledBack();
        closeQuietly(connection);
        if (rollbackFailure != null) {
            throw new PersistenceException("Physical rollback failed during request cleanup; connection discarded: "
                    + bound.getTransactionId(), rollbackFailure);
        }
        return true;
    }

    /**
     * The JDBC connection bound to this thread's active transaction. Repositories run every statement on it and
     * never close it; the owner's commit or rollback does.
     *
     * @throws IllegalStateException if this thread has no active transaction
     */
    public Connection currentConnection() {
        Connection connection = boundConnection.get();
        if (!isTransactionActive() || connection == null) {
            throw new IllegalStateException("No active transaction on this thread; call begin() first");
        }
        return connection;
    }

    private Connection openTransactionalConnection() {
        Connection connection = databaseConnection.getConnection();
        try {
            connection.setAutoCommit(false);
            return connection;
        } catch (SQLException e) {
            closeQuietly(connection);
            throw new PersistenceException("Unable to start a database transaction", e);
        }
    }

    /** @return the failure, or null if the rollback succeeded */
    private static SQLException physicalRollback(Connection connection) {
        if (connection == null) {
            return new SQLException("No connection was bound to the transaction");
        }
        try {
            connection.rollback();
            return null;
        } catch (SQLException e) {
            return e;
        }
    }

    private void complete(Transaction transaction, Connection connection) {
        transaction.markRolledBack();
        unbindAndClose(connection);
    }

    private void unbindAndClose(Connection connection) {
        currentTransaction.remove();
        boundConnection.remove();
        closeQuietly(connection);
    }

    private void releaseStaleConnection() {
        Connection stale = boundConnection.get();
        boundConnection.remove();
        currentTransaction.remove();
        closeQuietly(stale);
    }

    /** Closing never commits: auto-commit is still off, and the pool or driver discards uncommitted work. */
    private static void closeQuietly(Connection connection) {
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Failed to close transactional connection", e);
        }
    }

    private void requireBoundToCurrentThread(Transaction transaction) {
        if (currentTransaction.get() != transaction) {
            throw new IllegalStateException("Transaction " + transaction.getTransactionId()
                    + " is not bound to the current thread");
        }
    }
}
