package com.musecafe.middleware.security;

import com.musecafe.middleware.audit.AuditAction;
import com.musecafe.middleware.audit.AuditEntry;
import com.musecafe.middleware.audit.AuditLogger;
import java.util.Objects;
import java.util.Optional;

/**
 * Login, logout and session validation (UML D2). Session validity (authentication) is separate from
 * role checks (authorization, {@link AuthorizationManager}). Limitation L1: no login throttling.
 */
public class AuthenticationManager {

    private CredentialVerifier credentialVerifier;
    private SessionManager sessionManager;
    private AuditLogger auditLogger;

    public AuthenticationManager(CredentialVerifier credentialVerifier, SessionManager sessionManager, AuditLogger auditLogger) {
        this.credentialVerifier = Objects.requireNonNull(credentialVerifier, "credentialVerifier");
        this.sessionManager = Objects.requireNonNull(sessionManager, "sessionManager");
        this.auditLogger = Objects.requireNonNull(auditLogger, "auditLogger");
    }

    /** @return a new session for valid credentials, otherwise empty; both outcomes are audited */
    public Optional<Session> login(String email, String rawPassword) {
        Optional<AuthenticatedPrincipal> principal = credentialVerifier.verify(email, rawPassword);
        if (principal.isEmpty()) {
            auditLogger.record(new AuditEntry(null, AuditAction.LOGIN_FAILURE, "UserAccount", null,
                    "Failed login for " + email));
            return Optional.empty();
        }
        Session session = sessionManager.createSession(principal.get());
        auditLogger.record(new AuditEntry(session.getAccountId(), AuditAction.LOGIN_SUCCESS, "UserAccount",
                session.getAccountId(), "Login"));
        return Optional.of(session);
    }

    public void logout(String sessionToken) {
        sessionManager.findValidSession(sessionToken).ifPresent(session ->
                auditLogger.record(new AuditEntry(session.getAccountId(), AuditAction.LOGOUT, "UserAccount",
                        session.getAccountId(), "Logout")));
        sessionManager.invalidateSession(sessionToken);
    }

    public Optional<Session> authenticate(String sessionToken) {
        return sessionManager.findValidSession(sessionToken);
    }
}
