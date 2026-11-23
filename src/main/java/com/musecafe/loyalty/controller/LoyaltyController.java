package com.musecafe.loyalty.controller;

import com.musecafe.common.Money;
import com.musecafe.common.Role;
import com.musecafe.common.ValidationException;
import com.musecafe.loyalty.service.LoyaltyService;
import com.musecafe.middleware.routing.BaseController;
import com.musecafe.middleware.routing.Request;
import com.musecafe.middleware.routing.Response;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.security.Session;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * FC-08 controller (UML D6).
 * <ul>
 *   <li>enroll and balance (parameter {@code customerId}) need BARISTA or MANAGER.</li>
 *   <li>rewards: any signed-in user sees the active rewards; {@code redeemable} is computed for {@code customerId}
 *       only when the caller is BARISTA or MANAGER (otherwise it is false).</li>
 *   <li>createReward and deactivateReward need MANAGER (the service re-checks it from stored state).</li>
 * </ul>
 * <b>Open issue OI-J3-01:</b> the frozen constructor gives this controller no way to map the session's account to a
 * customer profile ID, so it cannot check that a CUSTOMER is asking about their own loyalty account. Customer
 * self-service is therefore not exposed here; staff act for the customer.
 */
public class LoyaltyController extends BaseController {

    private LoyaltyService loyaltyService;

    public LoyaltyController(LoyaltyService loyaltyService, AuthenticationManager authenticationManager,
                             AuthorizationManager authorizationManager) {
        super(authenticationManager, authorizationManager);
        this.loyaltyService = Objects.requireNonNull(loyaltyService, "loyaltyService");
    }

    @Override
    public Response handle(Request request, String action) {
        try {
            switch (action) {
                case "enroll": return handleEnroll(request);
                case "balance": return handleBalance(request);
                case "rewards": return handleRewards(request);
                case "createReward": return handleCreateReward(request);
                case "deactivateReward": return handleDeactivateReward(request);
                default: return Response.error(404, "Unknown action: " + action);
            }
        } catch (RuntimeException e) {
            return handleException(e);
        }
    }

    private Response handleEnroll(Request request) {
        requireRoles(request, Role.BARISTA, Role.MANAGER);
        return Response.created(loyaltyService.enrollCustomer(request.getUuidParameter("customerId")));
    }

    private Response handleBalance(Request request) {
        requireRoles(request, Role.BARISTA, Role.MANAGER);
        UUID customerId = request.getUuidParameter("customerId");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("pointsBalance", loyaltyService.getPointsBalance(customerId));
        body.put("tier", loyaltyService.getTier(customerId));
        return Response.ok(body);
    }

    private Response handleRewards(Request request) {
        Session session = requireSession(request);
        boolean staff = session.hasRole(Role.BARISTA) || session.hasRole(Role.MANAGER);
        UUID customerId = staff && request.getParameter("customerId") != null
                ? request.getUuidParameter("customerId") : null;
        return Response.ok(loyaltyService.listAvailableRewards(customerId));
    }

    private Response handleCreateReward(Request request) {
        Session session = requireRoles(request, Role.MANAGER);
        int pointsCost;
        Money discount;
        try {
            pointsCost = Integer.parseInt(Objects.requireNonNull(request.getParameter("pointsCost")));
            discount = Money.of(new BigDecimal(Objects.requireNonNull(request.getParameter("discountAmount"))));
        } catch (NumberFormatException | NullPointerException e) {
            throw new ValidationException("pointsCost and discountAmount must be valid numbers");
        }
        return Response.created(loyaltyService.createReward(request.getParameter("name"),
                request.getParameter("description"), pointsCost, discount, session.getAccountId()));
    }

    private Response handleDeactivateReward(Request request) {
        Session session = requireRoles(request, Role.MANAGER);
        loyaltyService.deactivateReward(request.getUuidParameter("rewardId"), session.getAccountId());
        return Response.ok(null);
    }

    private Session requireRoles(Request request, Role... roles) {
        Session session = requireSession(request);
        requireAnyRole(session, roles);
        return session;
    }
}
