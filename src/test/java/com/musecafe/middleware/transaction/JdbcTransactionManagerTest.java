package com.musecafe.middleware.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.middleware.data.DatabaseConnection;
import com.musecafe.middleware.data.PersistenceException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Physical behaviour of {@link JdbcTransactionManager} (PH-01 to PH-03) against a recording fake connection,
 * plus the T1–T9 rules that must still hold.
 */
class JdbcTransactionManagerTest {

    /** Records every call made on the connections it hands out. */
    static final class RecordingDatabase extends DatabaseConnection {
        final List<List<String>> calls = new ArrayList<>();
        boolean failCommit;
        boolean failRollback;
        boolean failSetAutoCommit;
        boolean failOpen;

        RecordingDatabase() {
            super("jdbc:fake", "sa", "");
        }

        @Override
        public Connection getConnection() {
            if (failOpen) {
                throw new PersistenceException("open failed", new SQLException("no database"));
            }
            List<String> log = new ArrayList<>();
            calls.add(log);
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class},
                    (proxy, method, args) -> {
                        String name = method.getName();
                        log.add(args == null ? name : name + "(" + args[0] + ")");
                        if (name.equals("commit") && failCommit) {
                            throw new SQLException("commit failed");
                        }
                        if (name.equals("rollback") && failRollback) {
                            throw new SQLException("rollback failed");
                        }
                        if (name.equals("setAutoCommit") && failSetAutoCommit) {
                            throw new SQLException("cannot disable auto-commit");
                        }
                        if (name.equals("isClosed")) {
                            return log.contains("close");
                        }
                        if (name.equals("hashCode")) {
                            return System.identityHashCode(proxy);
                        }
                        if (name.equals("equals")) {
                            return proxy == args[0];
                        }
                        return null;
                    });
        }
    }

    private final RecordingDatabase database = new RecordingDatabase();
    private final JdbcTransactionManager manager = new JdbcTransactionManager(database);

    @Test
    void ownerBeginOpensOneConnectionWithAutoCommitOffAndCommitClosesIt() {
        Transaction tx = manager.begin();
        Connection connection = manager.currentConnection();
        manager.commit(tx);

        assertEquals(1, database.calls.size());
        assertEquals(List.of("setAutoCommit(false)", "commit", "close"), database.calls.get(0));
        assertEquals(TransactionStatus.COMMITTED, tx.getStatus());
        assertFalse(manager.isTransactionActive());
        assertTrue(connection != null);
    }

    @Test
    void participantsShareTheOwnersConnectionAndOnlyTheOwnerCommits() {
        Transaction owner = manager.begin();
        Connection ownerConnection = manager.currentConnection();
        Transaction participant = manager.begin();
        assertSame(owner, participant);
        assertSame(ownerConnection, manager.currentConnection());

        manager.commit(participant);                                   // T2: depth only
        assertEquals(List.of("setAutoCommit(false)"), database.calls.get(0));
        manager.commit(owner);                                         // T4
        assertEquals(List.of("setAutoCommit(false)", "commit", "close"), database.calls.get(0));
        assertEquals(1, database.calls.size(), "no second connection for the participant");
    }

    @Test
    void rollbackRollsBackPhysicallyAndClosesTheConnection() {
        Transaction tx = manager.begin();
        manager.rollback(tx);
        assertEquals(List.of("setAutoCommit(false)", "rollback", "close"), database.calls.get(0));
        assertEquals(TransactionStatus.ROLLED_BACK, tx.getStatus());
        assertFalse(manager.isTransactionActive());
    }

    @Test
    void participantRollbackForcesPhysicalRollbackAtOwnerCommit() {
        Transaction owner = manager.begin();
        Transaction participant = manager.begin();
        manager.rollback(participant);                                 // T3
        assertTrue(owner.isRollbackOnly());

        assertThrows(IllegalStateException.class, () -> manager.commit(owner));   // T6
        assertEquals(List.of("setAutoCommit(false)", "rollback", "close"), database.calls.get(0));
        assertEquals(TransactionStatus.ROLLED_BACK, owner.getStatus());
        assertFalse(manager.isTransactionActive());
    }

    @Test
    void failedCommitRollsBackCompletesAndUnbinds() {
        database.failCommit = true;
        Transaction tx = manager.begin();
        PersistenceException failure = assertThrows(PersistenceException.class, () -> manager.commit(tx));
        assertTrue(failure.getMessage().contains("commit failed") || failure.getCause().getMessage().contains("commit failed"));
        assertEquals(List.of("setAutoCommit(false)", "commit", "rollback", "close"), database.calls.get(0));
        assertEquals(TransactionStatus.ROLLED_BACK, tx.getStatus());
        assertFalse(manager.isTransactionActive());
        manager.rollback(tx);                                          // T8: harmless no-op afterwards
    }

    @Test
    void failedRollbackStillCompletesDiscardsTheConnectionAndReportsIt() {
        database.failRollback = true;
        Transaction tx = manager.begin();
        assertThrows(PersistenceException.class, () -> manager.rollback(tx));
        assertEquals(List.of("setAutoCommit(false)", "rollback", "close"), database.calls.get(0));
        assertEquals(TransactionStatus.ROLLED_BACK, tx.getStatus());
        assertFalse(manager.isTransactionActive());
    }

    @Test
    void beginFailureLeavesNoBindingAndClosesTheConnection() {
        database.failSetAutoCommit = true;
        assertThrows(PersistenceException.class, manager::begin);
        assertEquals(List.of("setAutoCommit(false)", "close"), database.calls.get(0));
        assertFalse(manager.isTransactionActive());

        database.failSetAutoCommit = false;
        database.failOpen = true;
        assertThrows(PersistenceException.class, manager::begin);
        assertFalse(manager.isTransactionActive());
    }

    @Test
    void rollbackActiveTransactionRollsBackRegardlessOfDepthAndNeverCommits() {
        Transaction owner = manager.begin();
        manager.begin();                                               // leaked participant, depth 2
        assertTrue(manager.rollbackActiveTransaction());
        assertEquals(List.of("setAutoCommit(false)", "rollback", "close"), database.calls.get(0));
        assertEquals(TransactionStatus.ROLLED_BACK, owner.getStatus());
        assertFalse(manager.rollbackActiveTransaction(), "nothing left to clean up");
    }

    @Test
    void rollbackActiveTransactionFailureIsReportedAfterCleanup() {
        database.failRollback = true;
        manager.begin();
        assertThrows(PersistenceException.class, manager::rollbackActiveTransaction);
        assertFalse(manager.isTransactionActive());
        assertTrue(database.calls.get(0).contains("close"));
    }

    @Test
    void currentConnectionRequiresAnActiveTransaction() {
        assertThrows(IllegalStateException.class, manager::currentConnection);
    }

    @Test
    void completedOrForeignTransactionsAreRejected() throws Exception {
        Transaction tx = manager.begin();
        manager.commit(tx);
        assertThrows(IllegalStateException.class, () -> manager.commit(tx));          // T8

        Transaction mine = manager.begin();
        Transaction[] other = new Transaction[1];
        Thread thread = new Thread(() -> other[0] = manager.begin());
        thread.start();
        thread.join();
        assertThrows(IllegalStateException.class, () -> manager.commit(other[0]));    // T9
        manager.commit(mine);
        assertEquals(3, database.calls.size());
    }

    @Test
    void executorJoinsTheCallersTransactionAndMarksItRollbackOnlyOnFailure() {
        TransactionalJdbcExecutor executor = new TransactionalJdbcExecutor(manager);
        Transaction owner = manager.begin();
        Connection ownerConnection = manager.currentConnection();

        Connection seen = executor.execute(connection -> connection);
        assertSame(ownerConnection, seen, "repository work runs on the owner's connection");
        assertTrue(manager.isTransactionActive(), "a participant never completes the owner's transaction");

        assertThrows(PersistenceException.class, () -> executor.execute(connection -> {
            throw new SQLException("boom", "42000");
        }));
        assertTrue(owner.isRollbackOnly());
        assertThrows(IllegalStateException.class, () -> manager.commit(owner));
        assertEquals(1, database.calls.size());
    }

    @Test
    void executorWithoutCallerTransactionRunsItsOwnShortTransaction() {
        TransactionalJdbcExecutor executor = new TransactionalJdbcExecutor(manager);
        assertEquals("ok", executor.execute(connection -> "ok"));
        assertEquals(List.of("setAutoCommit(false)", "commit", "close"), database.calls.get(0));

        assertThrows(IllegalArgumentException.class, () -> executor.execute(connection -> {
            throw new IllegalArgumentException("domain failure");
        }));
        assertEquals(List.of("setAutoCommit(false)", "rollback", "close"), database.calls.get(1));
    }

    /**
     * Regression: an {@link Error} thrown by the JDBC work (for example {@code StackOverflowError} or
     * {@code OutOfMemoryError}) used to bypass the executor's rollback, leaving its short transaction bound to the
     * thread with an open connection. The next unit of work on that thread then joined the stale transaction as a
     * participant, so its commit never reached the database.
     */
    @Test
    void executorRollsBackItsOwnTransactionWhenTheWorkThrowsAnError() {
        TransactionalJdbcExecutor executor = new TransactionalJdbcExecutor(manager);

        AssertionError error = new AssertionError("simulated fatal error");
        assertSame(error, assertThrows(AssertionError.class, () -> executor.execute(connection -> {
            throw error;
        })), "the original Error propagates unchanged");

        assertFalse(manager.isTransactionActive(), "no transaction is left bound to the thread");
        assertEquals(List.of("setAutoCommit(false)", "rollback", "close"), database.calls.get(0));

        // The next unit of work on this thread runs (and commits) in a transaction of its own.
        Transaction next = manager.begin();
        manager.commit(next);
        assertEquals(TransactionStatus.COMMITTED, next.getStatus());
        assertEquals(List.of("setAutoCommit(false)", "commit", "close"), database.calls.get(1));
    }

    @Test
    void executorMarksTheCallersTransactionRollbackOnlyWhenTheWorkThrowsAnError() {
        TransactionalJdbcExecutor executor = new TransactionalJdbcExecutor(manager);
        Transaction owner = manager.begin();

        assertThrows(StackOverflowError.class, () -> executor.execute(connection -> {
            throw new StackOverflowError("simulated");
        }));

        assertTrue(owner.isRollbackOnly(), "a failed participant can never be committed by the owner");
        assertThrows(IllegalStateException.class, () -> manager.commit(owner));
        assertFalse(manager.isTransactionActive());
        assertEquals(List.of("setAutoCommit(false)", "rollback", "close"), database.calls.get(0));
    }

    @Test
    void deadlockAndLockTimeoutAreFlaggedAsConcurrencyConflicts() {
        assertTrue(TransactionalJdbcExecutor.translate(new SQLException("deadlock", "40001")).isConcurrencyConflict());
        assertTrue(TransactionalJdbcExecutor.translate(new SQLException("timeout", "HYT00")).isConcurrencyConflict());
        assertFalse(TransactionalJdbcExecutor.translate(new SQLException("syntax", "42000")).isConcurrencyConflict());
    }
}
