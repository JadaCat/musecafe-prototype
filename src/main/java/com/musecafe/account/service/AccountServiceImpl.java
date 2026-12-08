package com.musecafe.account.service;

import com.musecafe.account.model.CustomerProfile;
import com.musecafe.account.model.UserAccount;
import com.musecafe.account.repository.UserAccountRepository;
import com.musecafe.common.NotFoundException;
import com.musecafe.common.Role;
import com.musecafe.common.ValidationException;
import com.musecafe.middleware.audit.AuditAction;
import com.musecafe.middleware.audit.AuditEntry;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.middleware.security.AccessDeniedException;
import com.musecafe.middleware.security.PasswordHasher;
import com.musecafe.middleware.security.SessionManager;
import com.musecafe.middleware.transaction.Transaction;
import com.musecafe.middleware.transaction.TransactionManager;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * FC-01 service implementation (UML D2).
 * <p>
 * Every write runs in one transaction owned by this service. Role changes and deactivation invalidate the
 * account's sessions only after the commit returns (D2 F1); an invalidation failure is audited and retried
 * once, and residual stale-session risk is limitation L10. Repository calls require a repository
 * implementation (IC1).
 * <p><b>PLACEHOLDER (IC1, PH-08, PH-11, PH-13):</b> logic is implemented, but it runs only once repository implementations exist;
 * persistence and atomicity are not guaranteed in the structural phase (see docs/PLACEHOLDERS.md).
 */
public class AccountServiceImpl implements AccountService {

    private static final String TARGET = "UserAccount";

    private final UserAccountRepository accountRepository;
    private final PasswordHasher passwordHasher;
    private final SessionManager sessionManager;
    private final TransactionManager transactionManager;
    private final AuditLogger auditLogger;

    public AccountServiceImpl(UserAccountRepository accountRepository, PasswordHasher passwordHasher,
                              SessionManager sessionManager, TransactionManager transactionManager, AuditLogger auditLogger) {
        this.accountRepository = Objects.requireNonNull(accountRepository, "accountRepository");
        this.passwordHasher = Objects.requireNonNull(passwordHasher, "passwordHasher");
        this.sessionManager = Objects.requireNonNull(sessionManager, "sessionManager");
        this.transactionManager = Objects.requireNonNull(transactionManager, "transactionManager");
        this.auditLogger = Objects.requireNonNull(auditLogger, "auditLogger");
    }

    @Override
    public UUID registerCustomer(String email, String rawPassword, String firstName, String lastName, String phoneNumber) {
        requirePassword(rawPassword);
        return inTransaction(() -> {
            if (accountRepository.existsByEmail(normaliseEmail(email))) {
                throw new ValidationException("An account with this e-mail already exists");
            }
            UserAccount account = new UserAccount(email, passwordHasher.hash(rawPassword), Role.CUSTOMER);
            account.attachCustomerProfile(firstName, lastName, phoneNumber);
            account = accountRepository.save(account);
            auditLogger.record(new AuditEntry(account.getId(), AuditAction.CREATE, TARGET, account.getId(), "Customer registration"));
            return account.getId();
        });
    }

    @Override
    public UUID createStaffAccount(String email, String rawPassword, Role role, UUID createdByAccountId) {
        Objects.requireNonNull(role, "role");
        if (role == Role.CUSTOMER) {
            throw new ValidationException("Staff accounts require a staff role");
        }
        requirePassword(rawPassword);
        return inTransaction(() -> {
            requireAdministrator(createdByAccountId);
            if (accountRepository.existsByEmail(normaliseEmail(email))) {
                throw new ValidationException("An account with this e-mail already exists");
            }
            UserAccount account = accountRepository.save(new UserAccount(email, passwordHasher.hash(rawPassword), role));
            auditLogger.record(new AuditEntry(createdByAccountId, AuditAction.CREATE, TARGET, account.getId(),
                    "Staff account created with role " + role));
            return account.getId();
        });
    }

    @Override
    public AccountSummary getAccountSummary(UUID accountId) {
        return toSummary(findAccount(accountId));
    }

    @Override
    public Optional<AccountSummary> findAccountSummaryByCustomerId(UUID customerId) {
        return accountRepository.findByCustomerId(customerId).map(this::toSummary);
    }

    @Override
    public boolean isActiveCustomer(UUID customerId) {
        return accountRepository.findByCustomerId(customerId)
                .map(a -> a.isActive() && a.getCustomerProfile().isPresent())
                .orElse(false);
    }

    @Override
    public boolean isActiveAccount(UUID accountId) {
        return accountRepository.findById(accountId).map(UserAccount::isActive).orElse(false);
    }

    @Override
    public boolean hasRole(UUID accountId, Role role) {
        return accountRepository.findById(accountId)
                .map(a -> a.isActive() && a.hasRole(role))
                .orElse(false);
    }

    @Override
    public void updateCustomerProfile(UUID accountId, String firstName, String lastName, String phoneNumber) {
        inTransaction(() -> {
            UserAccount account = findAccount(accountId);
            account.updateCustomerProfile(firstName, lastName, phoneNumber);
            accountRepository.save(account);
            auditLogger.record(new AuditEntry(accountId, AuditAction.UPDATE, TARGET, accountId, "Customer profile updated"));
            return null;
        });
    }

    @Override
    public void changePassword(UUID accountId, String currentPassword, String newPassword) {
        requirePassword(newPassword);
        inTransaction(() -> {
            UserAccount account = findAccount(accountId);
            if (!account.matchesPassword(currentPassword, passwordHasher)) {
                throw new ValidationException("Current password is incorrect");
            }
            account.changePasswordHash(passwordHasher.hash(newPassword));
            accountRepository.save(account);
            auditLogger.record(new AuditEntry(accountId, AuditAction.UPDATE, TARGET, accountId, "Password changed"));
            return null;
        });
    }

    @Override
    public void assignRole(UUID accountId, Role role, UUID changedByAccountId) {
        Objects.requireNonNull(role, "role");
        inTransaction(() -> {
            requireAdministrator(changedByAccountId);
            UserAccount account = findAccount(accountId);
            account.assignRole(role);
            accountRepository.save(account);
            auditLogger.record(new AuditEntry(changedByAccountId, AuditAction.PERMISSION_CHANGE, TARGET, accountId,
                    "Role assigned: " + role));
            return null;
        });
        invalidateSessionsAfterCommit(accountId, changedByAccountId);
    }

    @Override
    public void revokeRole(UUID accountId, Role role, UUID changedByAccountId) {
        Objects.requireNonNull(role, "role");
        inTransaction(() -> {
            requireAdministrator(changedByAccountId);
            UserAccount account = findAccount(accountId);
            if (role == Role.ADMINISTRATOR && account.isActive() && account.hasRole(Role.ADMINISTRATOR)) {
                ensureAnotherActiveAdministrator(accountId);
            }
            account.revokeRole(role);
            accountRepository.save(account);
            auditLogger.record(new AuditEntry(changedByAccountId, AuditAction.PERMISSION_CHANGE, TARGET, accountId,
                    "Role revoked: " + role));
            return null;
        });
        invalidateSessionsAfterCommit(accountId, changedByAccountId);
    }

    @Override
    public void deactivateAccount(UUID accountId, UUID deactivatedByAccountId) {
        Objects.requireNonNull(deactivatedByAccountId, "deactivatedByAccountId");
        boolean changed = inTransaction(() -> {
            if (!accountId.equals(deactivatedByAccountId)) {
                requireAdministrator(deactivatedByAccountId);   // owner self-deactivation needs no admin role (F3)
            }
            UserAccount account = findAccount(accountId);
            if (!account.isActive()) {
                return false;                                    // idempotent
            }
            if (account.hasRole(Role.ADMINISTRATOR)) {
                ensureAnotherActiveAdministrator(accountId);     // F4 applies to self-deactivation too
            }
            account.deactivate();
            accountRepository.save(account);
            auditLogger.record(new AuditEntry(deactivatedByAccountId, AuditAction.PERMISSION_CHANGE, TARGET, accountId,
                    "Account deactivated"));
            return true;
        });
        if (changed) {
            invalidateSessionsAfterCommit(accountId, deactivatedByAccountId);
        }
    }

    private UserAccount findAccount(UUID accountId) {
        return accountRepository.findById(accountId).orElseThrow(() -> new NotFoundException(TARGET, accountId));
    }

    private AccountSummary toSummary(UserAccount account) {
        Optional<CustomerProfile> profile = account.getCustomerProfile();
        return new AccountSummary(account.getId(),
                profile.map(CustomerProfile::getId).orElse(null),
                account.getEmail(),
                profile.map(CustomerProfile::getFullName).orElse(account.getEmail()),
                account.getRoles(),
                account.isActive());
    }

    /** @throws AccessDeniedException unless the actor is an active ADMINISTRATOR (re-checked from stored state) */
    private void requireAdministrator(UUID actorAccountId) {
        boolean administrator = actorAccountId != null && accountRepository.findById(actorAccountId)
                .map(a -> a.isActive() && a.hasRole(Role.ADMINISTRATOR))
                .orElse(false);
        if (!administrator) {
            throw new AccessDeniedException("ADMINISTRATOR role required");
        }
    }

    /**
     * Last-administrator protection (D2 F4). Relies on {@link UserAccountRepository#countActiveByRole} locking
     * the matching rows inside the current transaction.
     */
    private void ensureAnotherActiveAdministrator(UUID accountId) {
        if (accountRepository.countActiveByRole(Role.ADMINISTRATOR) < 2) {
            throw new ValidationException("At least one active administrator is required (account " + accountId + ")");
        }
    }

    /** Post-commit session invalidation; failure is audited and retried once (residual risk L10). */
    private void invalidateSessionsAfterCommit(UUID accountId, UUID actorAccountId) {
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                sessionManager.invalidateSessionsForAccount(accountId);
                return;
            } catch (RuntimeException e) {
                auditLogger.record(new AuditEntry(actorAccountId, AuditAction.PERMISSION_CHANGE, TARGET, accountId,
                        "session invalidation failed (attempt " + attempt + "): " + e.getMessage()));
            }
        }
    }

    /**
     * Runs the work as one transaction owned (or joined) by this service: commit on success, rollback and rethrow
     * otherwise. Errors are rolled back too: otherwise the transaction would stay bound to the thread and the next
     * call on it would join the stale transaction instead of committing on its own.
     */
    private <T> T inTransaction(Supplier<T> work) {
        Transaction transaction = transactionManager.begin();
        try {
            T result = work.get();
            transactionManager.commit(transaction);
            return result;
        } catch (RuntimeException | Error e) {
            try {
                transactionManager.rollback(transaction);
            } catch (RuntimeException rollbackFailure) {
                e.addSuppressed(rollbackFailure);              // R-J2-01: keep the original failure
            }
            throw e;
        }
    }

    private static void requirePassword(String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new ValidationException("Password is required");
        }
    }

    private static String normaliseEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new ValidationException("Email is required");
        }
        return email.trim().toLowerCase();
    }
}
