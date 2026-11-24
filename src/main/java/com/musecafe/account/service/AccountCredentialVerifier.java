package com.musecafe.account.service;

import com.musecafe.account.model.UserAccount;
import com.musecafe.account.repository.UserAccountRepository;
import com.musecafe.middleware.security.AuthenticatedPrincipal;
import com.musecafe.middleware.security.CredentialVerifier;
import com.musecafe.middleware.security.PasswordHasher;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Account-side implementation of the middleware {@link CredentialVerifier} (dependency inversion, UML D2).
 * A successful verification updates the account's last-login timestamp and saves it (D2 F6): a single-row
 * update; if the save fails the exception propagates and the login fails.
 * <p><b>PLACEHOLDER (IC1, PH-08):</b> logic is implemented, but it runs only once repository implementations exist;
 * persistence and atomicity are not guaranteed in the structural phase (see docs/PLACEHOLDERS.md).
 */
public class AccountCredentialVerifier implements CredentialVerifier {

    private final UserAccountRepository accountRepository;
    private final PasswordHasher passwordHasher;
    /**
     * A valid hash of a random value, compared against when no account matches, so that an unknown e-mail or a
     * deactivated account costs the same single password-hash comparison as a wrong password (no timing-based
     * account enumeration). Nothing can match it.
     */
    private final String dummyHash;

    public AccountCredentialVerifier(UserAccountRepository accountRepository, PasswordHasher passwordHasher) {
        this.accountRepository = Objects.requireNonNull(accountRepository, "accountRepository");
        this.passwordHasher = Objects.requireNonNull(passwordHasher, "passwordHasher");
        this.dummyHash = passwordHasher.hash(UUID.randomUUID().toString());
    }

    @Override
    public Optional<AuthenticatedPrincipal> verify(String email, String rawPassword) {
        if (email == null || email.isBlank() || rawPassword == null) {
            return Optional.empty();
        }
        Optional<UserAccount> found = accountRepository.findByEmail(email.trim().toLowerCase());
        // Exactly one password-hash comparison on every path, whether or not the account exists or is active.
        boolean passwordMatches;
        if (found.isPresent()) {
            passwordMatches = found.get().matchesPassword(rawPassword, passwordHasher);
        } else {
            passwordHasher.matches(rawPassword, dummyHash);  // result ignored: the work is what matters
            passwordMatches = false;
        }
        if (!passwordMatches || !found.get().isActive()) {
            return Optional.empty();
        }
        UserAccount account = found.get();
        account.recordLogin();
        account = accountRepository.save(account);
        return Optional.of(new AuthenticatedPrincipal(account.getId(), account.getEmail(), account.getRoles()));
    }
}
