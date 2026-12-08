package com.musecafe.middleware.routing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.musecafe.common.Role;
import com.musecafe.middleware.audit.AuditEntry;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.middleware.security.AccessDeniedException;
import com.musecafe.middleware.security.AuthenticatedPrincipal;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthenticationRequiredException;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.security.Session;
import com.musecafe.middleware.security.SessionManager;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 401 for a missing or invalid session, 403 for a signed-in caller without permission (Milestone 2 decision 4). */
class BaseControllerTest {

    private static final AuditLogger NO_AUDIT = new AuditLogger() {
        @Override
        public void record(AuditEntry entry) {
        }

        @Override
        public List<AuditEntry> findByTarget(String targetType, UUID targetId) {
            return List.of();
        }
    };

    private final SessionManager sessions = new SessionManager(Duration.ofMinutes(5));

    /** "managerOnly" requires a session and the MANAGER role; "owner" throws a service-style access denial. */
    private final BaseController controller = new BaseController(
            new AuthenticationManager((e, p) -> Optional.empty(), sessions, NO_AUDIT), new AuthorizationManager()) {
        @Override
        public Response handle(Request request, String action) {
            try {
                Session session = requireSession(request);
                if (action.equals("managerOnly")) {
                    requireAnyRole(session, Role.MANAGER);
                }
                if (action.equals("owner")) {
                    throw new AccessDeniedException("Only the account owner may perform this action");
                }
                return Response.ok("ok");
            } catch (RuntimeException e) {
                return handleException(e);
            }
        }
    };

    private String customerToken() {
        return sessions.createSession(new AuthenticatedPrincipal(UUID.randomUUID(), "c@example.com",
                Set.of(Role.CUSTOMER))).getToken();
    }

    private Response call(String action, String token) {
        return controller.handle(new Request("GET", "/x", null, token), action);
    }

    @Test
    void missingUnknownOrInvalidatedSessionIs401() {
        assertEquals(401, call("any", null).getStatusCode());
        assertEquals(401, call("any", "not-a-session").getStatusCode());
        String token = customerToken();
        sessions.invalidateSession(token);
        Response response = call("any", token);
        assertEquals(401, response.getStatusCode());
        assertEquals("Authentication required", response.getMessage());
    }

    @Test
    void signedInWithoutTheRoleOrOwnershipIs403() {
        String token = customerToken();
        assertEquals(200, call("any", token).getStatusCode());
        assertEquals(403, call("managerOnly", token).getStatusCode());
        assertEquals(403, call("owner", token).getStatusCode());
    }

    @Test
    void authenticationRequiredIsStillAnAccessDeniedForExistingCallers() {
        assertInstanceOf(AccessDeniedException.class, new AuthenticationRequiredException("x"));
    }
}
