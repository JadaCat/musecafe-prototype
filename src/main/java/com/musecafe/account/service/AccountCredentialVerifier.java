package com.musecafe.account.service;

import com.musecafe.account.model.UserAccount;
import com.musecafe.account.repository.UserAccountRepository;
import com.musecafe.middleware.security.AuthenticatedPrincipal;
import com.musecafe.middleware.security.CredentialVerifier;
import com.musecafe.middleware.security.PasswordHasher;
import java.util.Objects;
import java.util.Optional;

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

    public AccountCredentialVerifier(UserAccountRepository accountRepository, PasswordHasher passwordHasher) {
        this.accountRepository = Objects.requireNonNull(accountRepository, "accountRepository");
        this.passwordHasher = Objects.requireNonNull(passwordHasher, "passwordHasher");
    }

    @Override
    public Optional<AuthenticatedPrincipal> verify(String email, String rawPassword) {
        if (email == null || email.isBlank() || rawPassword == null) {
            return Optional.empty();
        }
        Optional<UserAccount> match = accountRepository.findByEmail(email.trim().toLowerCase())
                .filter(UserAccount::isActive)
                .filter(account -> account.matchesPassword(rawPassword, passwordHasher));
        if (match.isEmpty()) {
            return Optional.empty();
        }
        UserAccount account = match.get();
        account.recordLogin();
        account = accountRepository.save(account);
        return Optional.of(new AuthenticatedPrincipal(account.getId(), account.getEmail(), account.getRoles()));
    }
}
