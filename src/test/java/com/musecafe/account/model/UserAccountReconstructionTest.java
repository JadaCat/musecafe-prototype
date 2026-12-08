package com.musecafe.account.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.common.Role;
import com.musecafe.common.ValidationException;
import com.musecafe.middleware.security.DefaultPasswordHasher;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Reconstruction constructors and restoreCustomerProfile keep stored identity and timestamps exactly. */
class UserAccountReconstructionTest {

    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 1, 2, 3, 4, 5, 123_456_789);
    private static final LocalDateTime UPDATED = LocalDateTime.of(2026, 2, 3, 4, 5, 6, 987_654_321);
    private static final LocalDateTime LOGIN = LocalDateTime.of(2026, 2, 1, 8, 0, 0, 1_000);

    @Test
    void accountReconstructionPreservesAllStoredState() {
        UUID id = UUID.randomUUID();
        DefaultPasswordHasher hasher = new DefaultPasswordHasher();
        String hash = hasher.hash("s3cret!");
        UserAccount account = new UserAccount(id, "Ann@Example.com ", hash, EnumSet.of(Role.MANAGER, Role.BARISTA),
                AccountStatus.DEACTIVATED, LOGIN, CREATED, UPDATED);

        assertEquals(id, account.getId());
        assertEquals("ann@example.com", account.getEmail());
        assertEquals(Set.of(Role.MANAGER, Role.BARISTA), account.getRoles());
        assertEquals(AccountStatus.DEACTIVATED, account.getStatus());
        assertEquals(LOGIN, account.getLastLoginAt());
        assertEquals(CREATED, account.getCreatedAt());
        assertEquals(UPDATED, account.getUpdatedAt());
        assertTrue(account.matchesPassword("s3cret!", hasher));
        assertEquals(hash, account.getPasswordHashForPersistence());
        assertTrue(account.getCustomerProfile().isEmpty());
    }

    @Test
    void reconstructedRoleSetIsACopy() {
        Set<Role> roles = EnumSet.of(Role.ADMINISTRATOR);
        UserAccount account = new UserAccount(UUID.randomUUID(), "a@b.c", "h", roles, AccountStatus.ACTIVE,
                null, CREATED, UPDATED);
        roles.add(Role.CUSTOMER);
        assertEquals(Set.of(Role.ADMINISTRATOR), account.getRoles());
    }

    @Test
    void reconstructionRejectsEmptyRolesAndBlankEmail() {
        assertThrows(ValidationException.class, () -> new UserAccount(UUID.randomUUID(), "a@b.c", "h",
                EnumSet.noneOf(Role.class), AccountStatus.ACTIVE, null, CREATED, UPDATED));
        assertThrows(ValidationException.class, () -> new UserAccount(UUID.randomUUID(), " ", "h",
                EnumSet.of(Role.CUSTOMER), AccountStatus.ACTIVE, null, CREATED, UPDATED));
        assertThrows(NullPointerException.class, () -> new UserAccount(UUID.randomUUID(), "a@b.c", "h",
                EnumSet.of(Role.CUSTOMER), AccountStatus.ACTIVE, null, CREATED, null));
    }

    @Test
    void restoreCustomerProfileKeepsTimestampsAndRejectsASecondProfile() {
        UserAccount account = new UserAccount(UUID.randomUUID(), "c@d.e", "h", EnumSet.of(Role.CUSTOMER),
                AccountStatus.ACTIVE, null, CREATED, UPDATED);
        UUID customerId = UUID.randomUUID();
        CustomerProfile profile = new CustomerProfile(customerId, "Ann", "Lee", "555-0100", CREATED, UPDATED);

        account.restoreCustomerProfile(profile);

        assertSame(profile, account.getCustomerProfile().orElseThrow());
        assertEquals(UPDATED, account.getUpdatedAt(), "restoring must not touch the account's updatedAt");
        assertEquals(customerId, profile.getId());
        assertEquals(CREATED, profile.getCreatedAt());
        assertEquals(UPDATED, profile.getUpdatedAt());
        assertEquals("Ann Lee", profile.getFullName());
        assertThrows(IllegalStateException.class, () -> account.restoreCustomerProfile(
                new CustomerProfile(UUID.randomUUID(), "X", "Y", null, CREATED, UPDATED)));
        assertThrows(IllegalStateException.class, () -> account.attachCustomerProfile("X", "Y", null));
    }

    @Test
    void reconstructedAccountStillEnforcesDomainRules() {
        UserAccount account = new UserAccount(UUID.randomUUID(), "e@f.g", "h", EnumSet.of(Role.CUSTOMER),
                AccountStatus.ACTIVE, null, CREATED, UPDATED);
        assertThrows(ValidationException.class, () -> account.revokeRole(Role.CUSTOMER));
        account.assignRole(Role.BARISTA);
        assertNotEquals(UPDATED, account.getUpdatedAt(), "a real change still marks the entity updated");
        assertFalse(account.hasRole(Role.ADMINISTRATOR));
    }

    @Test
    void profileReconstructionValidatesNames() {
        assertThrows(ValidationException.class,
                () -> new CustomerProfile(UUID.randomUUID(), " ", "Lee", null, CREATED, UPDATED));
    }
}
