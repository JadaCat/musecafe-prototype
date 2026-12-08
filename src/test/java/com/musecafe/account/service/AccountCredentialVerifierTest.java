package com.musecafe.account.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.account.model.UserAccount;
import com.musecafe.account.repository.jdbc.JdbcUserAccountRepository;
import com.musecafe.common.Role;
import com.musecafe.middleware.security.DefaultPasswordHasher;
import com.musecafe.middleware.security.PasswordHasher;
import com.musecafe.support.TestDatabase;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Regression (Milestone 2): login used to compute a password hash only for an existing, active account, so an
 * unknown e-mail or a deactivated account answered measurably faster than a wrong password (timing-based account
 * enumeration). Every verification now performs exactly one hash comparison. The test counts comparisons instead of
 * measuring time, so it is deterministic.
 */
class AccountCredentialVerifierTest {

    /** The real PBKDF2 hasher, counting comparisons. */
    static final class CountingHasher implements PasswordHasher {
        private final PasswordHasher delegate = new DefaultPasswordHasher();
        final AtomicInteger comparisons = new AtomicInteger();

        @Override
        public String hash(String rawPassword) {
            return delegate.hash(rawPassword);
        }

        @Override
        public boolean matches(String rawPassword, String hashedPassword) {
            comparisons.incrementAndGet();
            return delegate.matches(rawPassword, hashedPassword);
        }
    }

    private final TestDatabase db = new TestDatabase();
    private final JdbcUserAccountRepository repository = new JdbcUserAccountRepository(db.executor());
    private final CountingHasher hasher = new CountingHasher();
    private final AccountCredentialVerifier verifier = new AccountCredentialVerifier(repository, hasher);

    @AfterEach
    void tearDown() {
        db.close();
    }

    private void saveAccount(String email, String password, boolean active) {
        UserAccount account = new UserAccount(email, hasher.hash(password), Role.CUSTOMER);
        if (!active) {
            account.deactivate();
        }
        repository.save(account);
    }

    private int comparisonsFor(String email, String password) {
        hasher.comparisons.set(0);
        verifier.verify(email, password);
        return hasher.comparisons.get();
    }

    @Test
    void everyOutcomeCostsExactlyOnePasswordHashComparison() {
        saveAccount("active@example.com", "right-pw", true);
        saveAccount("inactive@example.com", "right-pw", false);

        assertEquals(1, comparisonsFor("unknown@example.com", "right-pw"), "unknown e-mail");
        assertEquals(1, comparisonsFor("active@example.com", "wrong-pw"), "wrong password");
        assertEquals(1, comparisonsFor("inactive@example.com", "right-pw"), "deactivated account");
        assertEquals(1, comparisonsFor("active@example.com", "right-pw"), "successful login");
    }

    @Test
    void outcomesAreUnchanged() {
        saveAccount("active@example.com", "right-pw", true);
        saveAccount("inactive@example.com", "right-pw", false);

        assertTrue(verifier.verify("Active@Example.com", "right-pw").isPresent());
        assertFalse(verifier.verify("active@example.com", "wrong-pw").isPresent());
        assertFalse(verifier.verify("inactive@example.com", "right-pw").isPresent(), "deactivated accounts never log in");
        assertFalse(verifier.verify("unknown@example.com", "right-pw").isPresent());
        assertFalse(verifier.verify("unknown@example.com", null).isPresent());
        assertTrue(repository.findByEmail("active@example.com").orElseThrow().getLastLoginAt() != null,
                "a successful login is still recorded");
    }
}
