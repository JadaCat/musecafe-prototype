package com.musecafe.middleware.routing;

import com.musecafe.common.NotFoundException;
import com.musecafe.common.Role;
import com.musecafe.common.ValidationException;
import com.musecafe.middleware.security.AccessDeniedException;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthenticationRequiredException;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.security.Session;
import java.util.Objects;

/** Shared session handling, role checks and error mapping for all module controllers (UML D1). */
public abstract class BaseController {

    private AuthenticationManager authenticationManager;
    private AuthorizationManager authorizationManager;

    protected BaseController(AuthenticationManager authenticationManager, AuthorizationManager authorizationManager) {
        this.authenticationManager = Objects.requireNonNull(authenticationManager, "authenticationManager");
        this.authorizationManager = Objects.requireNonNull(authorizationManager, "authorizationManager");
    }

    public abstract Response handle(Request request, String action);

    /**
     * @throws AuthenticationRequiredException (an {@link AccessDeniedException}) if the request carries no valid
     *                                         session; reported as 401 by {@link #handleException}
     */
    protected Session requireSession(Request request) {
        return authenticationManager.authenticate(request.getSessionToken())
                .orElseThrow(() -> new AuthenticationRequiredException("Authentication required"));
    }

    /** @throws AccessDeniedException if the session holds none of the roles */
    protected void requireAnyRole(Session session, Role... roles) {
        authorizationManager.requireAnyRole(session, roles);
    }

    /** Maps exceptions to responses: 400 validation, 403 access, 404 not found, 409 state conflict, otherwise 500. */
    protected Response handleException(RuntimeException exception) {
        if (exception instanceof ValidationException) {
            return Response.error(400, exception.getMessage());
        }
        if (exception instanceof AuthenticationRequiredException) {      // not signed in
            return Response.error(401, exception.getMessage());
        }
        if (exception instanceof AccessDeniedException) {                // signed in, not allowed
            return Response.error(403, exception.getMessage());
        }
        if (exception instanceof NotFoundException) {
            return Response.error(404, exception.getMessage());
        }
        if (exception instanceof IllegalStateException) {
            return Response.error(409, exception.getMessage());
        }
        return Response.error(500, "Internal server error");
    }
}
