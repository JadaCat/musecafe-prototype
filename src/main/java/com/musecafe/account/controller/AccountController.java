package com.musecafe.account.controller;

import com.musecafe.account.service.AccountService;
import com.musecafe.common.Role;
import com.musecafe.common.ValidationException;
import com.musecafe.middleware.routing.BaseController;
import com.musecafe.middleware.routing.Request;
import com.musecafe.middleware.routing.Response;
import com.musecafe.middleware.security.AccessDeniedException;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.security.Session;
import java.util.Objects;
import java.util.UUID;

/**
 * FC-01 controller (UML D2). Guards: register is public; updateProfile and changePassword are owner-only;
 * createStaff, assignRole and revokeRole need ADMINISTRATOR; deactivate is owner or ADMINISTRATOR.
 * The service re-checks administrator rights (defence in depth).
 */
public class AccountController extends BaseController {

    private AccountService accountService;

    public AccountController(AccountService accountService, AuthenticationManager authenticationManager,
                             AuthorizationManager authorizationManager) {
        super(authenticationManager, authorizationManager);
        this.accountService = Objects.requireNonNull(accountService, "accountService");
    }

    @Override
    public Response handle(Request request, String action) {
        try {
            switch (action) {
                case "register": return handleRegister(request);
                case "updateProfile": return handleUpdateProfile(request);
                case "changePassword": return handleChangePassword(request);
                case "createStaff": return handleCreateStaff(request);
                case "assignRole": return handleAssignRole(request);
                case "revokeRole": return handleRevokeRole(request);
                case "deactivate": return handleDeactivate(request);
                default: return Response.error(404, "Unknown action: " + action);
            }
        } catch (RuntimeException e) {
            return handleException(e);
        }
    }

    private Response handleRegister(Request request) {
        UUID id = accountService.registerCustomer(request.getParameter("email"), request.getParameter("password"),
                request.getParameter("firstName"), request.getParameter("lastName"), request.getParameter("phoneNumber"));
        return Response.created(id);
    }

    private Response handleUpdateProfile(Request request) {
        Session session = requireSession(request);
        UUID accountId = request.getUuidParameter("accountId");
        requireOwner(session, accountId);
        accountService.updateCustomerProfile(accountId, request.getParameter("firstName"),
                request.getParameter("lastName"), request.getParameter("phoneNumber"));
        return Response.ok(null);
    }

    private Response handleChangePassword(Request request) {
        Session session = requireSession(request);
        accountService.changePassword(session.getAccountId(), request.getParameter("currentPassword"),
                request.getParameter("newPassword"));
        return Response.ok(null);
    }

    private Response handleCreateStaff(Request request) {
        Session session = requireSession(request);
        requireAnyRole(session, Role.ADMINISTRATOR);
        UUID id = accountService.createStaffAccount(request.getParameter("email"), request.getParameter("password"),
                parseRole(request.getParameter("role")), session.getAccountId());
        return Response.created(id);
    }

    private Response handleAssignRole(Request request) {
        Session session = requireSession(request);
        requireAnyRole(session, Role.ADMINISTRATOR);
        accountService.assignRole(request.getUuidParameter("accountId"), parseRole(request.getParameter("role")),
                session.getAccountId());
        return Response.ok(null);
    }

    private Response handleRevokeRole(Request request) {
        Session session = requireSession(request);
        requireAnyRole(session, Role.ADMINISTRATOR);
        accountService.revokeRole(request.getUuidParameter("accountId"), parseRole(request.getParameter("role")),
                session.getAccountId());
        return Response.ok(null);
    }

    private Response handleDeactivate(Request request) {
        Session session = requireSession(request);
        UUID accountId = request.getUuidParameter("accountId");
        if (!accountId.equals(session.getAccountId())) {
            requireAnyRole(session, Role.ADMINISTRATOR);
        }
        accountService.deactivateAccount(accountId, session.getAccountId());
        return Response.ok(null);
    }

    private static void requireOwner(Session session, UUID accountId) {
        if (!session.getAccountId().equals(accountId)) {
            throw new AccessDeniedException("Only the account owner may perform this action");
        }
    }

    private static Role parseRole(String value) {
        try {
            return Role.valueOf(Objects.requireNonNull(value, "role"));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new ValidationException("Invalid role: " + value);
        }
    }
}
