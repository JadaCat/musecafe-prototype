package com.musecafe.account.service;

import com.musecafe.common.Role;
import java.util.Optional;
import java.util.UUID;

/** Public contract of FC-01 User &amp; Account Management (UML D2). */
public interface AccountService {

    /** Self-registration; always creates a CUSTOMER account with a customer profile. @return accountId */
    UUID registerCustomer(String email, String rawPassword, String firstName, String lastName, String phoneNumber);

    /** ADMINISTRATOR only (checked in the service). @return accountId */
    UUID createStaffAccount(String email, String rawPassword, Role role, UUID createdByAccountId);

    AccountSummary getAccountSummary(UUID accountId);

    Optional<AccountSummary> findAccountSummaryByCustomerId(UUID customerId);

    boolean isActiveCustomer(UUID customerId);

    boolean isActiveAccount(UUID accountId);

    /** @return true only if the account is ACTIVE and currently holds the role (re-checked from stored state) */
    boolean hasRole(UUID accountId, Role role);

    void updateCustomerProfile(UUID accountId, String firstName, String lastName, String phoneNumber);

    void changePassword(UUID accountId, String currentPassword, String newPassword);

    /** ADMINISTRATOR only; sessions of the account are invalidated after commit. */
    void assignRole(UUID accountId, Role role, UUID changedByAccountId);

    /** ADMINISTRATOR only; last-administrator protection; sessions invalidated after commit. */
    void revokeRole(UUID accountId, Role role, UUID changedByAccountId);

    /** Owner or ADMINISTRATOR; last-administrator protection; sessions invalidated after commit. */
    void deactivateAccount(UUID accountId, UUID deactivatedByAccountId);
}
