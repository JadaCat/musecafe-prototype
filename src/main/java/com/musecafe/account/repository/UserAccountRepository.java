package com.musecafe.account.repository;

import com.musecafe.account.model.UserAccount;
import com.musecafe.common.Role;
import com.musecafe.middleware.data.Repository;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence contract for accounts (UML D2). Implementation: IC1 (outside the structural phase).
 * Database: unique e-mail.
 * <p><b>PLACEHOLDER (IC1, PH-08, PH-09):</b> interface only; no implementation is shipped in the structural phase.
 */
public interface UserAccountRepository extends Repository<UserAccount, UUID> {

    Optional<UserAccount> findByEmail(String email);

    Optional<UserAccount> findByCustomerId(UUID customerId);

    boolean existsByEmail(String email);

    /**
     * Counts ACTIVE accounts holding the role. Contract (D2 F4): inside an active transaction the matching
     * account rows must be locked (e.g. select the rows FOR UPDATE, then count), so that concurrent role
     * revocations or deactivations cannot both pass the last-administrator check.
     */
    long countActiveByRole(Role role);
}
