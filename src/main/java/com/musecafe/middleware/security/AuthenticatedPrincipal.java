package com.musecafe.middleware.security;

import com.musecafe.common.Role;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Immutable result of a successful credential check; contains no password data (UML D2, value object). */
public final class AuthenticatedPrincipal {

    private final UUID accountId;
    private final String email;
    private final Set<Role> roles;

    public AuthenticatedPrincipal(UUID accountId, String email, Set<Role> roles) {
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.email = Objects.requireNonNull(email, "email");
        this.roles = Set.copyOf(Objects.requireNonNull(roles, "roles"));
    }

    public boolean hasRole(Role role) {
        return roles.contains(role);
    }

    public UUID getAccountId() {
        return accountId;
    }

    public String getEmail() {
        return email;
    }

    public Set<Role> getRoles() {
        return roles;
    }
}
