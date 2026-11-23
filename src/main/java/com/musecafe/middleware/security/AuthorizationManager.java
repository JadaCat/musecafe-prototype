package com.musecafe.middleware.security;

import com.musecafe.common.Role;
import java.util.Arrays;

/** Role checks against a session (UML D2). */
public class AuthorizationManager {

    public AuthorizationManager() {
        // Stateless.
    }

    /** @return true if the session is valid and holds at least one of the roles */
    public boolean hasAnyRole(Session session, Role... roles) {
        return session != null && session.isValid() && Arrays.stream(roles).anyMatch(session::hasRole);
    }

    /** @throws AccessDeniedException unless {@link #hasAnyRole} is true */
    public void requireAnyRole(Session session, Role... roles) {
        if (!hasAnyRole(session, roles)) {
            throw new AccessDeniedException("Requires one of the roles " + Arrays.toString(roles));
        }
    }
}
