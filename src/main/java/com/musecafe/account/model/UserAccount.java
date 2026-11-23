package com.musecafe.account.model;

import com.musecafe.common.BaseEntity;
import com.musecafe.common.Role;
import com.musecafe.common.ValidationException;
import com.musecafe.middleware.security.PasswordHasher;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Login identity with roles; owns the optional {@link CustomerProfile} (UML D2).
 * The password hash has no business getter: verification happens inside {@link #matchesPassword}; only the
 * persistence mapping reads it, through {@link #getPasswordHashForPersistence()}.
 */
public class UserAccount extends BaseEntity {

    private String email;
    private String passwordHash;
    private Set<Role> roles;
    private AccountStatus status;
    private LocalDateTime lastLoginAt;
    private CustomerProfile customerProfile;

    public UserAccount(String email, String passwordHash, Role initialRole) {
        if (email == null || email.isBlank()) {
            throw new ValidationException("Email is required");
        }
        this.email = email.trim().toLowerCase();
        this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash");
        this.roles = EnumSet.of(Objects.requireNonNull(initialRole, "initialRole"));
        this.status = AccountStatus.ACTIVE;
    }

    /**
     * Persistence reconstruction only (IC1): rebuilds a stored account with its stored identity, password hash,
     * roles, status, last login and both timestamps. No timestamp is changed. A stored customer profile is attached
     * afterwards with {@link #restoreCustomerProfile(CustomerProfile)}.
     *
     * @throws ValidationException if the email is blank or the role set is empty (an account keeps at least one role)
     */
    public UserAccount(UUID id, String email, String passwordHash, Set<Role> roles, AccountStatus status,
                       LocalDateTime lastLoginAt, LocalDateTime createdAt, LocalDateTime updatedAt) {
        super(id, createdAt, updatedAt);
        if (email == null || email.isBlank()) {
            throw new ValidationException("Email is required");
        }
        Objects.requireNonNull(roles, "roles");
        if (roles.isEmpty()) {
            throw new ValidationException("An account must keep at least one role");
        }
        this.email = email.trim().toLowerCase();
        this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash");
        this.roles = EnumSet.copyOf(roles);
        this.status = Objects.requireNonNull(status, "status");
        this.lastLoginAt = lastLoginAt;
    }

    /**
     * Persistence reconstruction only (IC1): attaches a stored profile without changing {@code updatedAt}.
     *
     * @throws IllegalStateException if a profile is already attached
     */
    public void restoreCustomerProfile(CustomerProfile profile) {
        Objects.requireNonNull(profile, "profile");
        if (customerProfile != null) {
            throw new IllegalStateException("Account already has a customer profile");
        }
        customerProfile = profile;
    }

    /**
     * Persistence mapping only (IC1): the stored password HASH, so a repository can write it back.
     * There is no plaintext password anywhere in this class; business code verifies with {@link #matchesPassword}.
     */
    public String getPasswordHashForPersistence() {
        return passwordHash;
    }

    /** @throws IllegalStateException if a profile is already attached */
    public CustomerProfile attachCustomerProfile(String firstName, String lastName, String phoneNumber) {
        if (customerProfile != null) {
            throw new IllegalStateException("Account already has a customer profile");
        }
        customerProfile = new CustomerProfile(firstName, lastName, phoneNumber);
        markUpdated();
        return customerProfile;
    }

    public Optional<CustomerProfile> getCustomerProfile() {
        return Optional.ofNullable(customerProfile);
    }

    /** @throws IllegalStateException if the account has no customer profile */
    public void updateCustomerProfile(String firstName, String lastName, String phoneNumber) {
        if (customerProfile == null) {
            throw new IllegalStateException("Account has no customer profile");
        }
        customerProfile.updateDetails(firstName, lastName, phoneNumber);
        markUpdated();
    }

    public boolean matchesPassword(String rawPassword, PasswordHasher hasher) {
        return hasher.matches(rawPassword, passwordHash);
    }

    public void changePasswordHash(String newPasswordHash) {
        this.passwordHash = Objects.requireNonNull(newPasswordHash, "newPasswordHash");
        markUpdated();
    }

    public boolean hasRole(Role role) {
        return roles.contains(role);
    }

    public void assignRole(Role role) {
        if (roles.add(Objects.requireNonNull(role, "role"))) {
            markUpdated();
        }
    }

    /** @throws ValidationException if this is the account's last role */
    public void revokeRole(Role role) {
        if (roles.contains(role) && roles.size() == 1) {
            throw new ValidationException("An account must keep at least one role");
        }
        if (roles.remove(role)) {
            markUpdated();
        }
    }

    public void recordLogin() {
        lastLoginAt = LocalDateTime.now();
        markUpdated();
    }

    public void deactivate() {
        if (status != AccountStatus.DEACTIVATED) {
            status = AccountStatus.DEACTIVATED;
            markUpdated();
        }
    }

    public void reactivate() {
        if (status != AccountStatus.ACTIVE) {
            status = AccountStatus.ACTIVE;
            markUpdated();
        }
    }

    public boolean isActive() {
        return status == AccountStatus.ACTIVE;
    }

    public String getEmail() {
        return email;
    }

    public Set<Role> getRoles() {
        return Collections.unmodifiableSet(roles);
    }

    public AccountStatus getStatus() {
        return status;
    }

    public LocalDateTime getLastLoginAt() {
        return lastLoginAt;
    }
}
