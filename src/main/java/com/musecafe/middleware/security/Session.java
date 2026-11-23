package com.musecafe.middleware.security;

import com.musecafe.common.Role;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Authenticated session (UML D2). Roles are copied at login, so they can become stale after a role
 * change until the session is invalidated or expires (limitation L10).
 */
public class Session {

    private String token;
    private UUID accountId;
    private Set<Role> roles;
    private LocalDateTime createdAt;
    private LocalDateTime expiresAt;
    private boolean active;

    public Session(String token, AuthenticatedPrincipal principal, LocalDateTime expiresAt) {
        Objects.requireNonNull(principal, "principal");
        this.token = Objects.requireNonNull(token, "token");
        this.accountId = principal.getAccountId();
        this.roles = Set.copyOf(principal.getRoles());
        this.createdAt = LocalDateTime.now();
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        this.active = true;
    }

    /** @return true if not invalidated and not expired */
    public boolean isValid() {
        return active && LocalDateTime.now().isBefore(expiresAt);
    }

    public void invalidate() {
        active = false;
    }

    public boolean hasRole(Role role) {
        return roles.contains(role);
    }

    public String getToken() {
        return token;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public Set<Role> getRoles() {
        return roles;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public boolean isActive() {
        return active;
    }
}
