package com.musecafe.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.musecafe.account.controller.AccountController;
import com.musecafe.account.controller.AuthController;
import com.musecafe.account.service.AccountService;
import com.musecafe.cart.controller.CartController;
import com.musecafe.dashboard.DashboardController;
import com.musecafe.menu.controller.MenuController;
import com.musecafe.order.controller.OrderController;
import com.musecafe.middleware.routing.RequestRouter;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.transaction.JdbcTransactionManager;
import com.musecafe.web.ApiRequestMapper;
import com.musecafe.web.ApiRoutes;
import com.musecafe.web.MoneyJsonModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Milestone 2 (P1): wires the existing front controller ({@link RequestRouter}) and module controllers behind the
 * Spring MVC adapter ({@code ApiGatewayController}), and registers the HTTP routes of the customer journey.
 * <p>
 * Only routes the customer journey needs are exposed. The other existing {@code AccountController} actions
 * (profile, password, staff and role administration) stay unmapped until a phase needs them.
 */
@Configuration(proxyBeanMethods = false)
public class WebApiConfiguration {

    @Bean
    public AuthorizationManager authorizationManager() {
        return new AuthorizationManager();
    }

    @Bean
    public RequestRouter requestRouter(JdbcTransactionManager museCafeTransactionManager) {
        return new RequestRouter(museCafeTransactionManager);
    }

    /** Money as an exact two-decimal string in every JSON response (Spring Boot registers Module beans). */
    @Bean
    public MoneyJsonModule moneyJsonModule() {
        return new MoneyJsonModule();
    }

    @Bean
    public ApiRequestMapper apiRequestMapper(ObjectMapper objectMapper) {
        return new ApiRequestMapper(objectMapper);
    }

    @Bean
    public AccountController accountController(AccountService accountService, AuthenticationManager authenticationManager,
                                               AuthorizationManager authorizationManager) {
        return new AccountController(accountService, authenticationManager, authorizationManager);
    }

    @Bean
    public AuthController authController(AuthenticationManager authenticationManager,
                                         AuthorizationManager authorizationManager, AccountService accountService) {
        return new AuthController(authenticationManager, authorizationManager, accountService);
    }

    @Bean
    public ApiRoutes apiRoutes(RequestRouter requestRouter, AccountController accountController,
                               AuthController authController, MenuController menuController,
                               CartController cartController, OrderController orderController,
                               DashboardController dashboardController) {
        ApiRoutes routes = new ApiRoutes(requestRouter);
        // P1: Login phase of the customer journey.
        routes.register("POST", "/api/accounts", accountController, "register");
        routes.register("POST", "/api/auth/login", authController, "login");
        routes.register("POST", "/api/auth/logout", authController, "logout");
        routes.register("GET", "/api/me", authController, "me");
        // P6: Dashboard (signed-in customers; account, cart and recent orders from the session's customer).
        routes.register("GET", "/api/dashboard", dashboardController, "view");
        // P2: Menu phase (public).
        routes.register("GET", "/api/menu", menuController, "listMenu");
        // P3: Cart phase (signed-in customers; the customer is always taken from the session).
        routes.register("GET", "/api/cart", cartController, "view");
        routes.register("DELETE", "/api/cart", cartController, "clear");
        routes.register("POST", "/api/cart/items", cartController, "addItem");
        routes.register("PUT", "/api/cart/items/{menuItemId}", cartController, "setQuantity");
        routes.register("DELETE", "/api/cart/items/{menuItemId}", cartController, "removeItem");
        // P5: Checkout and Order Confirmation (signed-in customers; own orders only).
        routes.register("POST", "/api/checkout", orderController, "checkout");
        routes.register("GET", "/api/orders", orderController, "listOrders");
        routes.register("GET", "/api/orders/{orderId}", orderController, "getOrder");
        routes.register("POST", "/api/orders/{orderId}/payment", orderController, "retryPayment");
        return routes;
    }
}
