package com.musecafe.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.account.model.UserAccount;
import com.musecafe.account.repository.UserAccountRepository;
import com.musecafe.account.repository.jdbc.JdbcUserAccountRepository;
import com.musecafe.common.Role;
import com.musecafe.common.ValidationException;
import com.musecafe.middleware.audit.AuditEntry;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.middleware.security.AuthenticatedPrincipal;
import com.musecafe.middleware.security.DefaultPasswordHasher;
import com.musecafe.middleware.security.SessionManager;
import com.musecafe.support.TestDatabase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The existing {@link AccountServiceImpl} (unchanged apart from rolling back on {@code Error} as well) running on the
 * real JDBC repository and transaction manager.
 */
class AccountServicePersistenceTest {

    /** Audit logger whose next record() call can be made to fail, to force a rollback after the writes. */
    static final class SwitchableAuditLogger implements AuditLogger {
        volatile boolean failNext;
        /** If set, the next record() call throws this Error (not a RuntimeException). */
        volatile Error errorNext;
        final List<AuditEntry> entries = new ArrayList<>();

        @Override
        public synchronized void record(AuditEntry entry) {
            if (errorNext != null) {
                Error error = errorNext;
                errorNext = null;
                throw error;
            }
            if (failNext) {
                failNext = false;
                throw new IllegalStateException("audit store unavailable");
            }
            entries.add(entry);
        }

        @Override
        public List<AuditEntry> findByTarget(String targetType, UUID targetId) {
            return List.of();
        }
    }

    private final TestDatabase db = new TestDatabase();
    private final JdbcUserAccountRepository repository = new JdbcUserAccountRepository(db.executor());
    private final DefaultPasswordHasher hasher = new DefaultPasswordHasher();
    private final SwitchableAuditLogger audit = new SwitchableAuditLogger();
    private final AccountServiceImpl service = new AccountServiceImpl(repository, hasher,
            new SessionManager(Duration.ofMinutes(30)), db.transactionManager(), audit);

    @AfterEach
    void tearDown() {
        db.transactionManager().rollbackActiveTransaction();
        db.close();
    }

    /**
     * Creates an active administrator directly (bootstrap: the service requires an administrator to create staff).
     * It also holds MANAGER, so revoking ADMINISTRATOR is never blocked by the separate "at least one role" rule and
     * the last-administrator rule is what is actually tested.
     */
    private UUID seedAdministrator(String email) {
        UserAccount admin = new UserAccount(email, hasher.hash("admin-pw"), Role.ADMINISTRATOR);
        admin.assignRole(Role.MANAGER);
        return repository.save(admin).getId();
    }

    @Test
    void registrationIsCommittedWithHashedPasswordAndProfile() {
        UUID id = service.registerCustomer("New@Example.com", "pa55word", "Ann", "Lee", "555-0100");

        AccountSummary summary = service.getAccountSummary(id);
        assertEquals("new@example.com", summary.getEmail());
        assertEquals("Ann Lee", summary.getDisplayName());
        assertEquals(Set.of(Role.CUSTOMER), summary.getRoles());
        assertTrue(summary.isCustomer());
        assertTrue(service.isActiveCustomer(summary.getCustomerId()));
        assertEquals(id, service.findAccountSummaryByCustomerId(summary.getCustomerId()).orElseThrow().getAccountId());

        UserAccount stored = repository.findById(id).orElseThrow();
        assertFalse(stored.getPasswordHashForPersistence().contains("pa55word"));
        assertTrue(stored.matchesPassword("pa55word", hasher));
        assertFalse(db.transactionManager().isTransactionActive(), "the service committed and unbound its transaction");
    }

    @Test
    void duplicateRegistrationIsRejected() {
        service.registerCustomer("dup@example.com", "pw", "Ann", "Lee", null);
        assertThrows(ValidationException.class,
                () -> service.registerCustomer("DUP@example.com", "pw", "Bob", "Ray", null));
        assertEquals(1, repository.findAll().size());
    }

    @Test
    void failureAfterTheInsertRollsBackTheRegistration() {
        audit.failNext = true;                    // fails after account, roles and profile were written
        assertThrows(IllegalStateException.class,
                () -> service.registerCustomer("rollback@example.com", "pw", "Ann", "Lee", null));

        assertFalse(repository.existsByEmail("rollback@example.com"), "account row rolled back");
        assertTrue(repository.findAll().isEmpty(), "roles and profile rolled back with it");
        assertFalse(db.transactionManager().isTransactionActive());
    }

    /**
     * Regression: an {@link Error} thrown inside a service transaction (here by the audit logger, after the account,
     * roles and profile were written) used to skip the rollback in {@code AccountServiceImpl.inTransaction}, which
     * caught only {@code RuntimeException}. The owner transaction stayed bound to the thread with its uncommitted
     * writes, so the next service call on that thread joined it as a participant: it reported success, but its
     * commit only decremented the depth and nothing was ever written to the database.
     */
    @Test
    void errorInsideAServiceTransactionRollsBackAndTheNextCallOnTheThreadCommits() throws SQLException {
        StackOverflowError error = new StackOverflowError("simulated");
        audit.errorNext = error;
        assertSame(error, assertThrows(StackOverflowError.class,
                () -> service.registerCustomer("error@example.com", "pw", "Ann", "Lee", null)),
                "the original Error propagates unchanged");

        assertFalse(db.transactionManager().isTransactionActive(), "no transaction is left bound to the thread");
        assertEquals(0, committedAccountsWithEmail("error@example.com"), "the failed registration was not committed");

        service.registerCustomer("next@example.com", "pw", "Bob", "Ray", null);
        assertEquals(1, committedAccountsWithEmail("next@example.com"),
                "the next call on the same thread runs in its own transaction and really commits");
        assertEquals(0, committedAccountsWithEmail("error@example.com"), "the failed registration stays rolled back");
        assertFalse(db.transactionManager().isTransactionActive());
    }

    /** Counts COMMITTED rows through an independent connection (never through the service's transaction). */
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

    @Test
    void failedProfileUpdateLeavesTheStoredProfileUnchanged() {
        UUID id = service.registerCustomer("profile@example.com", "pw", "Ann", "Lee", "555-0100");
        audit.failNext = true;
        assertThrows(IllegalStateException.class, () -> service.updateCustomerProfile(id, "Changed", "Name", null));
        assertEquals("Ann Lee", service.getAccountSummary(id).getDisplayName());

        service.updateCustomerProfile(id, "Anna", "Leigh", "555-0199");
        assertEquals("Anna Leigh", service.getAccountSummary(id).getDisplayName());
    }

    @Test
    void passwordChangePersistsOnlyAHash() {
        UUID id = service.registerCustomer("pw@example.com", "old-pass", "Ann", "Lee", null);
        service.changePassword(id, "old-pass", "new-pass");
        UserAccount stored = repository.findById(id).orElseThrow();
        assertTrue(stored.matchesPassword("new-pass", hasher));
        assertFalse(stored.matchesPassword("old-pass", hasher));
        assertFalse(stored.getPasswordHashForPersistence().contains("new-pass"));
    }

    @Test
    void credentialVerifierRecordsTheLoginPersistently() {
        UUID id = service.registerCustomer("login@example.com", "pw", "Ann", "Lee", null);
        AccountCredentialVerifier verifier = new AccountCredentialVerifier(repository, hasher);

        Optional<AuthenticatedPrincipal> principal = verifier.verify("LOGIN@example.com", "pw");
        assertTrue(principal.isPresent());
        assertTrue(repository.findById(id).orElseThrow().getLastLoginAt() != null);
        assertTrue(verifier.verify("login@example.com", "wrong").isEmpty());
    }

    @Test
    void staffCreationAndRoleChangesUseStoredAdministratorState() {
        UUID admin = seedAdministrator("admin@example.com");
        UUID barista = service.createStaffAccount("barista@example.com", "pw", Role.BARISTA, admin);
        service.assignRole(barista, Role.MANAGER, admin);
        assertTrue(service.hasRole(barista, Role.MANAGER));
        service.revokeRole(barista, Role.BARISTA, admin);
        assertEquals(Set.of(Role.MANAGER), service.getAccountSummary(barista).getRoles());

        assertThrows(RuntimeException.class, () -> service.assignRole(admin, Role.MANAGER, barista),
                "a non-administrator cannot change roles");
    }

    @Test
    void lastAdministratorCannotBeRevokedOrDeactivated() {
        UUID onlyAdmin = seedAdministrator("only@example.com");
        ValidationException revoke = assertThrows(ValidationException.class,
                () -> service.revokeRole(onlyAdmin, Role.ADMINISTRATOR, onlyAdmin));
        assertTrue(revoke.getMessage().contains("active administrator"), revoke.getMessage());
        ValidationException deactivate = assertThrows(ValidationException.class,
                () -> service.deactivateAccount(onlyAdmin, onlyAdmin));
        assertTrue(deactivate.getMessage().contains("active administrator"), deactivate.getMessage());

        UUID secondAdmin = seedAdministrator("second@example.com");
        service.revokeRole(onlyAdmin, Role.ADMINISTRATOR, secondAdmin);   // allowed once another admin exists
        assertFalse(service.hasRole(onlyAdmin, Role.ADMINISTRATOR));
        assertThrows(ValidationException.class, () -> service.deactivateAccount(secondAdmin, secondAdmin));
        service.assignRole(onlyAdmin, Role.ADMINISTRATOR, secondAdmin);
        assertTrue(service.hasRole(onlyAdmin, Role.ADMINISTRATOR));
        assertTrue(service.isActiveAccount(onlyAdmin));
    }

    /**
     * Test decorator that widens the race window: after counting administrators, each caller waits (up to 1 s) for
     * the other caller to have counted too. Without locking, both counts see "2" and both revocations succeed.
     * With correct locking the second caller is blocked inside its own count, so the first one times out here,
     * commits, and the second then counts the committed state.
     */
    static final class PausingRepository implements UserAccountRepository {
        private final UserAccountRepository delegate;
        volatile CyclicBarrier bothCounted = new CyclicBarrier(2);

        PausingRepository(UserAccountRepository delegate) {
            this.delegate = delegate;
        }

        @Override
        public long countActiveByRole(Role role) {
            long count = delegate.countActiveByRole(role);
            try {
                bothCounted.await(1, TimeUnit.SECONDS);
            } catch (TimeoutException | BrokenBarrierException expectedWhenLocked) {
                // The other transaction is waiting for our locks: proceed alone.
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return count;
        }

        @Override public UserAccount save(UserAccount entity) { return delegate.save(entity); }
        @Override public Optional<UserAccount> findById(UUID id) { return delegate.findById(id); }
        @Override public List<UserAccount> findAll() { return delegate.findAll(); }
        @Override public boolean existsById(UUID id) { return delegate.existsById(id); }
        @Override public Optional<UserAccount> findByEmail(String email) { return delegate.findByEmail(email); }
        @Override public Optional<UserAccount> findByCustomerId(UUID customerId) { return delegate.findByCustomerId(customerId); }
        @Override public boolean existsByEmail(String email) { return delegate.existsByEmail(email); }
    }

    /**
     * Two administrators revoke each other's administrator role at the same moment, repeatedly, with the race window
     * forced open by {@link PausingRepository}. Whatever the interleaving (one waits for the other's locks, or H2
     * aborts one as a deadlock victim), at least one active administrator must remain and the two revocations must
     * never both succeed.
     */
    @Test
    void concurrentAdministratorRevocationsNeverRemoveTheLastAdministrator() throws Exception {
        PausingRepository pausing = new PausingRepository(repository);
        AccountServiceImpl racingService = new AccountServiceImpl(pausing, hasher,
                new SessionManager(Duration.ofMinutes(30)), db.transactionManager(), audit);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 5; round++) {
                pausing.bothCounted = new CyclicBarrier(2);
                UUID a = seedAdministrator("a" + round + "@example.com");
                UUID b = seedAdministrator("b" + round + "@example.com");
                // Keep the pair isolated: revoke every other administrator first.
                for (UserAccount other : repository.findAll()) {
                    if (!other.getId().equals(a) && !other.getId().equals(b) && other.hasRole(Role.ADMINISTRATOR)) {
                        other.deactivate();
                        repository.save(other);
                    }
                }
                CyclicBarrier start = new CyclicBarrier(2);
                Callable<Boolean> aRevokesB = () -> attempt(start, () -> racingService.revokeRole(b, Role.ADMINISTRATOR, a));
                Callable<Boolean> bRevokesA = () -> attempt(start, () -> racingService.revokeRole(a, Role.ADMINISTRATOR, b));
                Future<Boolean> first = pool.submit(aRevokesB);
                Future<Boolean> second = pool.submit(bRevokesA);
                boolean firstSucceeded = first.get(30, TimeUnit.SECONDS);
                boolean secondSucceeded = second.get(30, TimeUnit.SECONDS);

                assertFalse(firstSucceeded && secondSucceeded, "round " + round + ": both revocations succeeded");
                assertTrue(firstSucceeded || secondSucceeded,
                        "round " + round + ": one revocation should succeed (the race must reach the administrator check)");
                assertTrue(repository.countActiveByRole(Role.ADMINISTRATOR) >= 1,
                        "round " + round + ": no active administrator left");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static boolean attempt(CyclicBarrier start, Runnable work) throws Exception {
        start.await(10, TimeUnit.SECONDS);
        try {
            work.run();
            return true;
        } catch (RuntimeException expected) {
            // ValidationException (last-administrator rule), AccessDeniedException (actor no longer an
            // administrator) or PersistenceException (deadlock victim / lock timeout) are all safe outcomes.
            return false;
        }
    }
}
