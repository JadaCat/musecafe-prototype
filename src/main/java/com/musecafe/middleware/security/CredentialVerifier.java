package com.musecafe.middleware.security;

import java.util.Optional;

/**
 * Credential check, defined in middleware and implemented by the account module
 * ({@code AccountCredentialVerifier}) — dependency inversion (UML D2).
 */
public interface CredentialVerifier {

    /** @return the principal for valid credentials of an active account, otherwise empty */
    Optional<AuthenticatedPrincipal> verify(String email, String rawPassword);
}
