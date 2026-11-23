package com.musecafe.account.service;

import com.musecafe.common.Role;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Immutable account view for other modules; contains no password data (UML D2, DTO). */
public final class AccountSummary {

    private final UUID accountId;
    private final UUID customerId;
    private final String email;
    private final String displayName;
    private final Set<Role> roles;
    private final boolean active;

    public AccountSummary(UUID accountId, UUID customerId, String email, String displayName, Set<Role> roles, boolean active) {
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.customerId = customerId;
        this.email = email;
        this.displayName = displayName;
        this.roles = Set.copyOf(roles);
        this.active = active;
    }

    /** @return true if the account has a customer profile */
    public boolean isCustomer() {
        return customerId != null;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public String getEmail() {
        return email;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Set<Role> getRoles() {
        return roles;
    }

    public boolean isActive() {
        return active;
    }
}
