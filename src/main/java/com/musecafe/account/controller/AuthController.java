package com.musecafe.account.controller;

import com.musecafe.account.service.AccountService;
import com.musecafe.common.Role;
import com.musecafe.middleware.routing.BaseController;
import com.musecafe.middleware.routing.Request;
import com.musecafe.middleware.routing.Response;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.security.Session;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Milestone 2 (P1): sign-in, sign-out and "who am I" for the customer journey.
 * <p>
 * Sessions come from the existing {@link AuthenticationManager} (in-memory {@code SessionManager}, approved design);
 * both login outcomes are audited there. The caller's identity is always taken from the session, never from request
 * parameters.
 */
public class AuthController extends BaseController {

    /** Same message for an unknown e-mail, a wrong password and a deactivated account (no account enumeration). */
    static final String INVALID_CREDENTIALS = "Invalid email or password";

    private final AuthenticationManager authenticationManager;
    private final AccountService accountService;

    public AuthController(AuthenticationManager authenticationManager, AuthorizationManager authorizationManager,
                          AccountService accountService) {
        super(authenticationManager, authorizationManager);
        this.authenticationManager = Objects.requireNonNull(authenticationManager, "authenticationManager");
        this.accountService = Objects.requireNonNull(accountService, "accountService");
    }

    /** Result of a successful login. The token is the bearer credential for every later request. */
    public record LoginResult(String token, UUID accountId, Set<Role> roles, LocalDateTime expiresAt) {
    }

    @Override
    public Response handle(Request request, String action) {
        try {
            switch (action) {
                case "login": return handleLogin(request);
                case "logout": return handleLogout(request);
                case "me": return handleMe(request);
                default: return Response.error(404, "Unknown action: " + action);
            }
        } catch (RuntimeException e) {
            return handleException(e);
        }
    }

    private Response handleLogin(Request request) {
        String email = request.getParameter("email");
        String password = request.getParameter("password");
        if (email == null || email.isBlank() || password == null || password.isEmpty()) {
            return Response.error(400, "email and password are required");
        }
        Optional<Session> session = authenticationManager.login(email, password);
        if (session.isEmpty()) {
            return Response.error(401, INVALID_CREDENTIALS);
        }
        Session s = session.get();
        return Response.ok(new LoginResult(s.getToken(), s.getAccountId(), s.getRoles(), s.getExpiresAt()));
    }

    private Response handleLogout(Request request) {
        Session session = requireSession(request);           // 401 if the token is not a valid session
        authenticationManager.logout(session.getToken());
        return Response.ok(null);
    }

    private Response handleMe(Request request) {
        Session session = requireSession(request);
        return Response.ok(accountService.getAccountSummary(session.getAccountId()));
    }
}
