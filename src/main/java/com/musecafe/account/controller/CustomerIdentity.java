package com.musecafe.account.controller;

import com.musecafe.account.service.AccountService;
import com.musecafe.common.Role;
import com.musecafe.middleware.security.AccessDeniedException;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.security.Session;
import java.util.Objects;
import java.util.UUID;

/**
 * Resolves the customer id of a signed-in session (Milestone 2), for controllers whose actions are a customer's own
 * (cart, orders). The id always comes from the session's account, never from the request.
 */
public class CustomerIdentity {

    private final AccountService accountService;
    private final AuthorizationManager authorizationManager;

    public CustomerIdentity(AccountService accountService, AuthorizationManager authorizationManager) {
        this.accountService = Objects.requireNonNull(accountService, "accountService");
        this.authorizationManager = Objects.requireNonNull(authorizationManager, "authorizationManager");
    }

    /**
     * @return the customer id of the session's account
     * @throws AccessDeniedException if the session lacks the CUSTOMER role or the account has no customer profile (403)
     */
    public UUID requireCustomerId(Session session) {
        authorizationManager.requireAnyRole(session, Role.CUSTOMER);
        UUID customerId = accountService.getAccountSummary(session.getAccountId()).getCustomerId();
        if (customerId == null) {
            throw new AccessDeniedException("Only customer accounts can do this");
        }
        return customerId;
    }
}
