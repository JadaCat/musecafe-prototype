package com.musecafe.account.repository.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.account.model.AccountStatus;
import com.musecafe.account.model.CustomerProfile;
import com.musecafe.account.model.UserAccount;
import com.musecafe.common.Role;
import com.musecafe.common.ValidationException;
import com.musecafe.middleware.security.DefaultPasswordHasher;
import com.musecafe.middleware.transaction.JdbcTransactionManager;
import com.musecafe.middleware.transaction.Transaction;
import com.musecafe.support.TestDatabase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** {@link JdbcUserAccountRepository} against a real H2 database created from schema.sql. */
class JdbcUserAccountRepositoryTest {

    private final TestDatabase db = new TestDatabase();
    private final JdbcTransactionManager tm = db.transactionManager();
    private final JdbcUserAccountRepository repository = new JdbcUserAccountRepository(db.executor());
    private final DefaultPasswordHasher hasher = new DefaultPasswordHasher();

    @AfterEach
    void tearDown() {
        tm.rollbackActiveTransaction();
        db.close();
    }

    private UserAccount newCustomer(String email) {
        UserAccount account = new UserAccount(email, hasher.hash("pw-" + email), Role.CUSTOMER);
        account.attachCustomerProfile("Ann", "Lee", "555-0100");
        return account;
    }

    private UserAccount newStaff(String email, Role role) {
        return new UserAccount(email, hasher.hash("pw"), role);
    }

    @Test
    void roundTripPreservesIdentityTimestampsRolesStatusAndProfile() {
        UserAccount account = newCustomer("Ann@Example.com");
        account.assignRole(Role.BARISTA);
        account.recordLogin();
        repository.save(account);
        CustomerProfile profile = account.getCustomerProfile().orElseThrow();

        UserAccount loaded = repository.findById(account.getId()).orElseThrow();

        assertEquals(account.getId(), loaded.getId());
        assertEquals("ann@example.com", loaded.getEmail());
        assertEquals(account.getCreatedAt(), loaded.getCreatedAt());
        assertEquals(account.getUpdatedAt(), loaded.getUpdatedAt());
        assertEquals(account.getLastLoginAt(), loaded.getLastLoginAt());
        assertEquals(Set.of(Role.CUSTOMER, Role.BARISTA), loaded.getRoles());
        assertEquals(AccountStatus.ACTIVE, loaded.getStatus());
        CustomerProfile loadedProfile = loaded.getCustomerProfile().orElseThrow();
        assertEquals(profile.getId(), loadedProfile.getId());
        assertEquals(profile.getCreatedAt(), loadedProfile.getCreatedAt());
        assertEquals(profile.getUpdatedAt(), loadedProfile.getUpdatedAt());
        assertEquals("Ann Lee", loadedProfile.getFullName());
        assertEquals("555-0100", loadedProfile.getPhoneNumber());
    }

    @Test
    void exactNanosecondTimestampsSurviveTheDatabase() {
        LocalDateTime created = LocalDateTime.of(2026, 3, 4, 5, 6, 7, 123_456_789);
        LocalDateTime updated = LocalDateTime.of(2026, 3, 5, 5, 6, 7, 987_654_321);
        UserAccount account = new UserAccount(UUID.randomUUID(), "nanos@example.com", hasher.hash("x"),
                Set.of(Role.MANAGER), AccountStatus.ACTIVE, null, created, updated);
        repository.save(account);

        UserAccount loaded = repository.findByEmail("nanos@example.com").orElseThrow();
        assertEquals(created, loaded.getCreatedAt());
        assertEquals(updated, loaded.getUpdatedAt());
        assertEquals(null, loaded.getLastLoginAt());
    }

    @Test
    void onlyThePasswordHashIsStored() throws SQLException {
        UserAccount account = new UserAccount("hash@example.com", hasher.hash("CorrectHorse9"), Role.CUSTOMER);
        repository.save(account);

        String stored;
        try (Connection c = db.rawConnection();
             PreparedStatement ps = c.prepareStatement("SELECT PASSWORD_HASH FROM USER_ACCOUNTS WHERE ID = ?")) {
            ps.setObject(1, account.getId());
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                stored = rs.getString(1);
            }
        }
        assertNotEquals("CorrectHorse9", stored);
        assertFalse(stored.contains("CorrectHorse9"));
        assertTrue(stored.startsWith("120000:"), "PBKDF2 format iterations:salt:hash");
        assertTrue(repository.findById(account.getId()).orElseThrow().matchesPassword("CorrectHorse9", hasher));
        assertFalse(repository.findById(account.getId()).orElseThrow().matchesPassword("wrong", hasher));
    }

    @Test
    void updatesRolesStatusPasswordAndProfile() {
        UserAccount account = newCustomer("update@example.com");
        repository.save(account);

        UserAccount loaded = repository.findById(account.getId()).orElseThrow();
        loaded.assignRole(Role.MANAGER);
        loaded.revokeRole(Role.CUSTOMER);
        loaded.updateCustomerProfile("Anna", "Leigh", null);
        loaded.changePasswordHash(hasher.hash("new-pass"));
        loaded.deactivate();
        repository.save(loaded);

        UserAccount reloaded = repository.findById(account.getId()).orElseThrow();
        assertEquals(Set.of(Role.MANAGER), reloaded.getRoles());
        assertEquals(AccountStatus.DEACTIVATED, reloaded.getStatus());
        assertEquals("Anna Leigh", reloaded.getCustomerProfile().orElseThrow().getFullName());
        assertEquals(null, reloaded.getCustomerProfile().orElseThrow().getPhoneNumber());
        assertEquals(account.getCustomerProfile().orElseThrow().getId(), reloaded.getCustomerProfile().orElseThrow().getId());
        assertTrue(reloaded.matchesPassword("new-pass", hasher));
        assertEquals(loaded.getUpdatedAt(), reloaded.getUpdatedAt());
        assertEquals(account.getCreatedAt(), reloaded.getCreatedAt(), "createdAt never changes on update");
        assertEquals(1, repository.findAll().size());
    }

    @Test
    void finders() {
        UserAccount customer = newCustomer("find@example.com");
        UserAccount staff = newStaff("staff@example.com", Role.BARISTA);
        repository.save(customer);
        repository.save(staff);
        UUID customerId = customer.getCustomerProfile().orElseThrow().getId();

        assertEquals(customer.getId(), repository.findByEmail("  FIND@example.com ").orElseThrow().getId());
        assertEquals(customer.getId(), repository.findByCustomerId(customerId).orElseThrow().getId());
        assertTrue(repository.findByCustomerId(staff.getId()).isEmpty(), "an account id is not a customer id");
        assertTrue(repository.findById(UUID.randomUUID()).isEmpty());
        assertTrue(repository.findByEmail("nobody@example.com").isEmpty());
        assertTrue(repository.existsById(staff.getId()));
        assertFalse(repository.existsById(UUID.randomUUID()));
        assertTrue(repository.existsByEmail("STAFF@example.com"));
        assertFalse(repository.existsByEmail("nobody@example.com"));

        List<UserAccount> all = repository.findAll();
        assertEquals(2, all.size());
        assertTrue(all.stream().anyMatch(a -> a.getId().equals(customer.getId()) && a.getCustomerProfile().isPresent()));
        assertTrue(all.stream().anyMatch(a -> a.getId().equals(staff.getId()) && a.getCustomerProfile().isEmpty()));
    }

    @Test
    void duplicateEmailIsRejectedByTheDatabase() {
        repository.save(newCustomer("dup@example.com"));
        ValidationException failure = assertThrows(ValidationException.class,
                () -> repository.save(newCustomer("DUP@example.com")));
        assertTrue(failure.getMessage().contains("already exists"));
        assertEquals(1, repository.findAll().size());
    }

    @Test
    void countActiveByRoleCountsOnlyActiveHolders() {
        UserAccount a1 = newStaff("a1@example.com", Role.ADMINISTRATOR);
        UserAccount a2 = newStaff("a2@example.com", Role.ADMINISTRATOR);
        UserAccount a3 = newStaff("a3@example.com", Role.ADMINISTRATOR);
        a3.deactivate();
        repository.save(a1);
        repository.save(a2);
        repository.save(a3);
        repository.save(newStaff("m@example.com", Role.MANAGER));

        assertEquals(2, repository.countActiveByRole(Role.ADMINISTRATOR));
        assertEquals(1, repository.countActiveByRole(Role.MANAGER));
        assertEquals(0, repository.countActiveByRole(Role.BARISTA));
    }

    @Test
    void commitPersistsAndRollbackDiscardsEverythingInTheTransaction() {
        Transaction committed = tm.begin();
        UserAccount kept = newCustomer("kept@example.com");
        repository.save(kept);
        tm.commit(committed);

        Transaction rolledBack = tm.begin();
        UserAccount discarded = newCustomer("discarded@example.com");
        repository.save(discarded);
        UserAccount changed = repository.findById(kept.getId()).orElseThrow();
        changed.assignRole(Role.MANAGER);
        repository.save(changed);
        assertTrue(repository.existsByEmail("discarded@example.com"), "visible inside its own transaction");
        tm.rollback(rolledBack);

        assertFalse(repository.existsByEmail("discarded@example.com"));
        assertEquals(Set.of(Role.CUSTOMER), repository.findById(kept.getId()).orElseThrow().getRoles(),
                "the role change was rolled back");
    }

    @Test
    void uncommittedWorkIsInvisibleToOtherConnections() throws Exception {
        Transaction tx = tm.begin();
        repository.save(newCustomer("pending@example.com"));
        try (Connection other = db.rawConnection();
             PreparedStatement ps = other.prepareStatement("SELECT COUNT(*) FROM USER_ACCOUNTS")) {
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                assertEquals(0, rs.getInt(1), "nothing is visible before commit");
            }
            tm.commit(tx);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                assertEquals(1, rs.getInt(1), "visible after commit");
            }
        }
    }

    @Test
    void failedStatementInsideATransactionMakesTheOwnerRollBack() {
        repository.save(newCustomer("taken@example.com"));
        Transaction tx = tm.begin();
        repository.save(newCustomer("first@example.com"));
        assertThrows(ValidationException.class, () -> repository.save(newCustomer("taken@example.com")));
        assertTrue(tx.isRollbackOnly());
        assertThrows(IllegalStateException.class, () -> tm.commit(tx));
        assertFalse(repository.existsByEmail("first@example.com"), "the whole transaction was rolled back");
    }

    /**
     * D2 F4 / PH-09: while one transaction holds the administrator-row locks from countActiveByRole and revokes an
     * administrator, a second countActiveByRole must wait, and must then count the committed result.
     */
    @Test
    void countActiveByRoleLocksRowsAndRecountsAfterWaiting() throws Exception {
        UserAccount a1 = newStaff("lock1@example.com", Role.ADMINISTRATOR);
        a1.assignRole(Role.MANAGER);
        UserAccount a2 = newStaff("lock2@example.com", Role.ADMINISTRATOR);
        repository.save(a1);
        repository.save(a2);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Transaction first = tm.begin();
            assertEquals(2, repository.countActiveByRole(Role.ADMINISTRATOR));

            CountDownLatch secondStarted = new CountDownLatch(1);
            Future<Long> secondCount = pool.submit(() -> {
                Transaction second = tm.begin();
                try {
                    secondStarted.countDown();
                    long count = repository.countActiveByRole(Role.ADMINISTRATOR);
                    tm.commit(second);
                    return count;
                } catch (RuntimeException e) {
                    tm.rollback(second);
                    throw e;
                }
            });
            assertTrue(secondStarted.await(5, TimeUnit.SECONDS));
            Thread.sleep(500);
            assertFalse(secondCount.isDone(), "the second transaction must wait for the administrator-row locks");

            UserAccount revoked = repository.findById(a1.getId()).orElseThrow();
            revoked.revokeRole(Role.ADMINISTRATOR);
            repository.save(revoked);
            tm.commit(first);

            assertEquals(1L, secondCount.get(10, TimeUnit.SECONDS),
                    "after waiting, the count reflects the committed revocation");
        } finally {
            pool.shutdownNow();
        }
    }
}
