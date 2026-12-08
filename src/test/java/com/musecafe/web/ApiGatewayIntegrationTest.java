package com.musecafe.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.musecafe.common.Role;
import com.musecafe.middleware.routing.BaseController;
import com.musecafe.middleware.routing.Request;
import com.musecafe.middleware.routing.Response;
import com.musecafe.middleware.security.AuthenticatedPrincipal;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.security.Session;
import com.musecafe.middleware.security.SessionManager;
import com.musecafe.middleware.transaction.JdbcTransactionManager;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The adapter end to end with test-only routes: path variables reach the controller and cannot be overridden,
 * 401/403 come through as HTTP statuses, and every request goes through the router's transaction cleanup.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ApiGatewayIntegrationTest {

    /** Test-only controller, registered on test-only routes. */
    static final class ProbeController extends BaseController {
        private final JdbcTransactionManager transactionManager;

        ProbeController(AuthenticationManager authenticationManager, JdbcTransactionManager transactionManager) {
            super(authenticationManager, new AuthorizationManager());
            this.transactionManager = transactionManager;
        }

        @Override
        public Response handle(Request request, String action) {
            try {
                switch (action) {
                    case "echo":
                        return Response.ok(Map.of("path", request.getPath(), "params", request.getParameters()));
                    case "managerOnly": {
                        Session session = requireSession(request);
                        requireAnyRole(session, Role.MANAGER);
                        return Response.ok("manager");
                    }
                    case "leak":
                        transactionManager.begin();                  // never completed: a leaked transaction
                        return Response.ok("looks fine");
                    default:
                        return Response.error(404, "Unknown action");
                }
            } catch (RuntimeException e) {
                return handleException(e);
            }
        }
    }

    @TestConfiguration
    static class ProbeRoutes {
        @Bean
        ProbeController probeController(AuthenticationManager authenticationManager,
                                        JdbcTransactionManager museCafeTransactionManager, ApiRoutes routes) {
            ProbeController probe = new ProbeController(authenticationManager, museCafeTransactionManager);
            routes.register("POST", "/api/test/items/{itemId}", probe, "echo");
            routes.register("GET", "/api/test/manager", probe, "managerOnly");
            routes.register("POST", "/api/test/leak", probe, "leak");
            return probe;
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private SessionManager sessions;

    @Autowired
    private JdbcTransactionManager transactionManager;

    @Test
    void pathVariablesReachTheControllerAndCannotBeOverridden() throws Exception {
        mvc.perform(post("/api/test/items/item-7?itemId=query&note=hi").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemId\":\"body\",\"quantity\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.path").value("/api/test/items/{itemId}"))
                .andExpect(jsonPath("$.data.params.itemId").value("item-7"))
                .andExpect(jsonPath("$.data.params.quantity").value("2"))
                .andExpect(jsonPath("$.data.params.note").value("hi"));
    }

    @Test
    void unauthenticatedIs401AndSignedInWithoutTheRoleIs403() throws Exception {
        mvc.perform(get("/api/test/manager")).andExpect(status().isUnauthorized());

        String customer = sessions.createSession(new AuthenticatedPrincipal(UUID.randomUUID(), "c@example.com",
                Set.of(Role.CUSTOMER))).getToken();
        mvc.perform(get("/api/test/manager").header("Authorization", "Bearer " + customer))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.status").value(403));

        String manager = sessions.createSession(new AuthenticatedPrincipal(UUID.randomUUID(), "m@example.com",
                Set.of(Role.MANAGER))).getToken();
        mvc.perform(get("/api/test/manager").header("Authorization", "Bearer " + manager))
                .andExpect(status().isOk());
    }

    @Test
    void aLeakedTransactionIsRolledBackAtTheRequestBoundary() throws Exception {
        mvc.perform(post("/api/test/leak"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.message").value("Request failed; changes were rolled back"));
        assertFalse(transactionManager.isTransactionActive(), "nothing is left bound to the request thread");
    }
}
