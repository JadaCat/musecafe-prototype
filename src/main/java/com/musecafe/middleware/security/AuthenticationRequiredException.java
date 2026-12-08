package com.musecafe.middleware.security;

/**
 * The caller has no valid session (missing, unknown, expired or invalidated token). Reported as HTTP 401, whereas a
 * plain {@link AccessDeniedException} (signed in, but not allowed) is reported as HTTP 403.
 * <p>
 * It extends {@link AccessDeniedException} so that every existing caller that handles access denial keeps working.
 */
@SuppressWarnings("serial")
public class AuthenticationRequiredException extends AccessDeniedException {

    public AuthenticationRequiredException(String message) {
        super(message);
    }
}
