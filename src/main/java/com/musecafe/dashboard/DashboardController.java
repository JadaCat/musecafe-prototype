package com.musecafe.dashboard;

import com.musecafe.account.controller.CustomerIdentity;
import com.musecafe.middleware.routing.BaseController;
import com.musecafe.middleware.routing.Request;
import com.musecafe.middleware.routing.Response;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.security.Session;
import java.util.Objects;

/**
 * {@code GET /api/dashboard} (Milestone 2 P6). Needs a signed-in customer (401 without a valid session, 403 for an
 * account that is not a customer); the account and customer always come from the session, and no request parameter
 * is read.
 */
public class DashboardController extends BaseController {

    private final DashboardService dashboardService;
    private final CustomerIdentity customerIdentity;

    public DashboardController(DashboardService dashboardService, CustomerIdentity customerIdentity,
                               AuthenticationManager authenticationManager, AuthorizationManager authorizationManager) {
        super(authenticationManager, authorizationManager);
        this.dashboardService = Objects.requireNonNull(dashboardService, "dashboardService");
        this.customerIdentity = Objects.requireNonNull(customerIdentity, "customerIdentity");
    }

    @Override
    public Response handle(Request request, String action) {
        try {
            if (!action.equals("view")) {
                return Response.error(404, "Unknown action: " + action);
            }
            Session session = requireSession(request);
            customerIdentity.requireCustomerId(session);       // CUSTOMER role and a customer profile, else 403
            return Response.ok(dashboardService.getDashboard(session.getAccountId()));
        } catch (RuntimeException e) {
            return handleException(e);
        }
    }
}
