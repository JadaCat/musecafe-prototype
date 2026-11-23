package com.musecafe.middleware.security;

/** The caller is not authenticated or lacks the required permission (UML D2). Not a DomainException by design. */
@SuppressWarnings("serial")
public class AccessDeniedException extends RuntimeException {

    public AccessDeniedException(String message) {
        super(message);
    }
}
