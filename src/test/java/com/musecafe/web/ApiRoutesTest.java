package com.musecafe.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.musecafe.middleware.audit.AuditEntry;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.middleware.routing.BaseController;
import com.musecafe.middleware.routing.Request;
import com.musecafe.middleware.routing.RequestRouter;
import com.musecafe.middleware.routing.Response;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.security.SessionManager;
import com.musecafe.middleware.transaction.Transaction;
import com.musecafe.middleware.transaction.TransactionManager;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Route templates resolve to the template the {@link RequestRouter} knows, with their path variables. */
class ApiRoutesTest {

    /** Echoes the request it received, so the test can see what the router dispatched. */
    static final class EchoController extends BaseController {
        EchoController() {
            super(new AuthenticationManager((e, p) -> Optional.empty(), new SessionManager(Duration.ofMinutes(1)),
                    new AuditLogger() {
                        @Override
                        public void record(AuditEntry entry) {
                        }

                        @Override
                        public List<AuditEntry> findByTarget(String targetType, UUID targetId) {
                            return List.of();
                        }
                    }), new AuthorizationManager());
        }

        @Override
        public Response handle(Request request, String action) {
            return Response.ok(Map.of("action", action, "path", request.getPath(), "params", request.getParameters()));
        }
    }

    /** No transaction is ever active: the router's cleanup is a no-op. */
    static final TransactionManager NO_TRANSACTIONS = new TransactionManager() {
        @Override
        public Transaction begin() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void commit(Transaction transaction) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void rollback(Transaction transaction) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isTransactionActive() {
            return false;
        }

        @Override
        public boolean rollbackActiveTransaction() {
            return false;
        }
    };

    private final RequestRouter router = new RequestRouter(NO_TRANSACTIONS);
    private final ApiRoutes routes = new ApiRoutes(router);
    private final EchoController echo = new EchoController();

    @Test
    void literalAndTemplateRoutesResolveToTheirTemplateWithVariables() {
        routes.register("GET", "/api/me", echo, "me");
        routes.register("get", "/api/orders/{orderId}", echo, "getOrder");

        ApiRoutes.Matched me = assertInstanceOf(ApiRoutes.Matched.class, routes.resolve("GET", "/api/me"));
        assertEquals("/api/me", me.template());
        assertEquals(Map.of(), me.variables());

        ApiRoutes.Matched order = assertInstanceOf(ApiRoutes.Matched.class, routes.resolve("get", "/api/orders/abc-123"));
        assertEquals("/api/orders/{orderId}", order.template());
        assertEquals(Map.of("orderId", "abc-123"), order.variables());
    }

    @Test
    void theRouterDispatchesTheTemplateRegisteredForTheMatch() {
        routes.register("PUT", "/api/cart/items/{menuItemId}", echo, "setQuantity");
        ApiRoutes.Matched matched = assertInstanceOf(ApiRoutes.Matched.class,
                routes.resolve("PUT", "/api/cart/items/42"));

        Response response = router.dispatch(new Request("PUT", matched.template(), matched.variables(), null));

        assertEquals(200, response.getStatusCode());
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) response.getBody();
        assertEquals("setQuantity", body.get("action"));
        assertEquals(Map.of("menuItemId", "42"), body.get("params"));
    }

    @Test
    void wrongMethodReportsTheAllowedMethodsAndUnknownPathReportsNoRoute() {
        routes.register("GET", "/api/cart", echo, "view");
        routes.register("DELETE", "/api/cart", echo, "clear");

        ApiRoutes.MethodNotAllowed notAllowed = assertInstanceOf(ApiRoutes.MethodNotAllowed.class,
                routes.resolve("POST", "/api/cart"));
        assertEquals(Set.of("DELETE", "GET"), notAllowed.allowedMethods());

        assertInstanceOf(ApiRoutes.NoRoute.class, routes.resolve("GET", "/api/nothing"));
        assertInstanceOf(ApiRoutes.NoRoute.class, routes.resolve("GET", "/api/cart/extra"));
    }

    @Test
    void duplicateRegistrationIsRejected() {
        routes.register("GET", "/api/me", echo, "me");
        assertThrows(IllegalArgumentException.class, () -> routes.register("get", "/api/me", echo, "other"));
    }
}
