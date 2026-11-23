package com.musecafe.middleware.security;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory session store (UML D2). Sessions are not shared between application instances.
 */
public class SessionManager {

    private Map<String, Session> sessions;
    private Duration sessionDuration;

    public SessionManager(Duration sessionDuration) {
        this.sessionDuration = Objects.requireNonNull(sessionDuration, "sessionDuration");
        this.sessions = new ConcurrentHashMap<>();
    }

    public Session createSession(AuthenticatedPrincipal principal) {
        Session session = new Session(generateToken(), principal, LocalDateTime.now().plus(sessionDuration));
        sessions.put(session.getToken(), session);
        return session;
    }

    /** @return the session if it exists and is valid; expired or invalidated sessions are removed */
    public Optional<Session> findValidSession(String token) {
        if (token == null) {
            return Optional.empty();
        }
        Session session = sessions.get(token);
        if (session == null) {
            return Optional.empty();
        }
        if (!session.isValid()) {
            sessions.remove(token);
            return Optional.empty();
        }
        return Optional.of(session);
    }

    public void invalidateSession(String token) {
        if (token == null) {
            return;
        }
        Session session = sessions.remove(token);
        if (session != null) {
            session.invalidate();
        }
    }

    /** Invalidates every session of the account; called after a committed role change or deactivation (D2 F1). */
    public void invalidateSessionsForAccount(UUID accountId) {
        Objects.requireNonNull(accountId, "accountId");
        sessions.values().removeIf(session -> {
            if (accountId.equals(session.getAccountId())) {
                session.invalidate();
                return true;
            }
            return false;
        });
    }

    private String generateToken() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
