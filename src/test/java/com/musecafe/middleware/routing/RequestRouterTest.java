package com.musecafe.middleware.routing;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.middleware.audit.AuditEntry;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.middleware.data.PersistenceException;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.security.SessionManager;
import com.musecafe.middleware.transaction.JdbcTransactionManager;
import com.musecafe.middleware.transaction.Transaction;
import com.musecafe.middleware.transaction.TransactionManager;
import com.musecafe.support.TestDatabase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Request-boundary transaction cleanup in {@link RequestRouter#dispatch(Request)} (UML D1, C2 / D1-C1). */
class RequestRouterTest {

    private static final AuditLogger NO_AUDIT = new AuditLogger() {
        @Override
        public void record(AuditEntry entry) {
        }

        @Override
        public List<AuditEntry> findByTarget(String targetType, UUID targetId) {
            return List.of();
        }
    };

    /** A controller whose behaviour is supplied by the test. */
    private static final class TestController extends BaseController {
        private final Supplier<Response> behaviour;

        TestController(Supplier<Response> behaviour) {
            super(new AuthenticationManager((email, password) -> Optional.empty(),
                    new SessionManager(Duration.ofMinutes(1)), NO_AUDIT), new AuthorizationManager());
            this.behaviour = behaviour;
        }

        @Override
        public Response handle(Request request, String action) {
            return behaviour.get();
        }
    }

    private static final Request REQUEST = new Request("POST", "/test", null, null);

    private final TestDatabase db = new TestDatabase();
    private final JdbcTransactionManager transactionManager = db.transactionManager();

    @AfterEach
    void tearDown() {
        transactionManager.rollbackActiveTransaction();
        db.close();
    }

    private static RequestRouter routerFor(TransactionManager transactionManager, Supplier<Response> behaviour) {
        RequestRouter router = new RequestRouter(transactionManager);
        router.registerRoute(new Route("POST", "/test", new TestController(behaviour), "test"));
        return router;
    }

    /** Begins a transaction, writes one account row and never completes the transaction (a leak). */
    private String leakTransactionWithAnUncommittedWrite() {
        String email = "leak-" + UUID.randomUUID() + "@example.com";
        transactionManager.begin();
        try (PreparedStatement ps = transactionManager.currentConnection().prepareStatement(
                "INSERT INTO USER_ACCOUNTS (ID, EMAIL, PASSWORD_HASH, STATUS, CREATED_AT, UPDATED_AT) "
                        + "VALUES (?, ?, 'hash', 'ACTIVE', ?, ?)")) {
            LocalDateTime now = LocalDateTime.now();
            ps.setObject(1, UUID.randomUUID());
            ps.setString(2, email);
            ps.setObject(3, now);
            ps.setObject(4, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return email;
    }

    private long committedAccountsWithEmail(String email) throws SQLException {
        try (Connection connection = db.rawConnection();
             PreparedStatement ps = connection.prepareStatement("SELECT COUNT(*) FROM USER_ACCOUNTS WHERE EMAIL = ?")) {
            ps.setString(1, email);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    /** Existing behaviour, unchanged: a RuntimeException becomes a 500 and a leaked transaction is rolled back. */
    @Test
    void runtimeExceptionAfterALeakIsReportedAsA500AndTheLeakIsRolledBack() throws SQLException {
        String[] email = new String[1];
        RequestRouter router = routerFor(transactionManager, () -> {
            email[0] = leakTransactionWithAnUncommittedWrite();
            throw new IllegalArgumentException("controller bug");
        });

        Response response = router.dispatch(REQUEST);

        assertEquals(500, response.getStatusCode());
        assertEquals("Request failed; changes were rolled back", response.getMessage());
        assertFalse(transactionManager.isTransactionActive(), "the leaked transaction is unbound");
        assertEquals(0, committedAccountsWithEmail(email[0]), "the leaked write was rolled back, never committed");
    }

    /**
     * Regression: an {@link Error} escaping the controller used to skip the request-boundary cleanup, leaving the
     * leaked transaction (and its uncommitted writes and row locks) bound to the worker thread for the next request.
     */
    @Test
    void errorEscapingTheControllerPropagatesAfterTheLeakedTransactionIsRolledBack() throws SQLException {
        StackOverflowError error = new StackOverflowError("simulated");
        String[] email = new String[1];
        RequestRouter router = routerFor(transactionManager, () -> {
            email[0] = leakTransactionWithAnUncommittedWrite();
            throw error;
        });

        assertSame(error, assertThrows(StackOverflowError.class, () -> router.dispatch(REQUEST)),
                "the original Error propagates unchanged");

        assertFalse(transactionManager.isTransactionActive(), "no transaction is left bound to the thread");
        assertEquals(0, committedAccountsWithEmail(email[0]), "the leaked write was rolled back, never committed");

        // The next transaction on this thread is a fresh owner, not a participant in the leaked one.
        Transaction next = transactionManager.begin();
        transactionManager.commit(next);
        assertFalse(next.isActive());
        assertFalse(transactionManager.isTransactionActive());
    }

    /** If the cleanup itself fails while an Error propagates, the Error still wins and carries the cleanup failure. */
    @Test
    void cleanupFailureDuringAnErrorIsAttachedToTheErrorAsSuppressed() {
        PersistenceException cleanupFailure = new PersistenceException("rollback failed", new SQLException("gone"));
        AtomicInteger cleanups = new AtomicInteger();
        TransactionManager failingCleanup = new TransactionManager() {
            @Override
            public Transaction begin() {
                throw new UnsupportedOperationException();
            }

            @Override
            public void commit(Transaction transaction) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void rollback(Transaction transaction) {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean isTransactionActive() {
                return true;
            }

            @Override
            public boolean rollbackActiveTransaction() {
                cleanups.incrementAndGet();
                throw cleanupFailure;
            }
        };
        OutOfMemoryError error = new OutOfMemoryError("simulated");
        RequestRouter router = routerFor(failingCleanup, () -> {
            throw error;
        });

        assertSame(error, assertThrows(OutOfMemoryError.class, () -> router.dispatch(REQUEST)));
        assertEquals(1, cleanups.get(), "request-boundary cleanup ran exactly once");
        assertArrayEquals(new Throwable[] {cleanupFailure}, error.getSuppressed());
    }

    /** Existing behaviour, unchanged: a normal response passes through when nothing leaked. */
    @Test
    void successfulResponsePassesThroughWhenNoTransactionLeaked() {
        Response ok = Response.ok("fine");
        RequestRouter router = routerFor(transactionManager, () -> ok);

        assertSame(ok, router.dispatch(REQUEST));
        assertTrue(!transactionManager.isTransactionActive());
    }
}
