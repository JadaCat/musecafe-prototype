package com.musecafe.config;

import com.musecafe.account.controller.CustomerIdentity;
import com.musecafe.account.service.AccountService;
import com.musecafe.cart.service.CartService;
import com.musecafe.dashboard.DashboardController;
import com.musecafe.dashboard.DashboardService;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.order.service.OrderService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Milestone 2 (P6): wires the customer dashboard. The route is in {@link WebApiConfiguration}. */
@Configuration(proxyBeanMethods = false)
public class DashboardModuleConfiguration {

    @Bean
    public DashboardService dashboardService(AccountService accountService, CartService cartService,
                                             OrderService orderService) {
        return new DashboardService(accountService, cartService, orderService);
    }

    @Bean
    public DashboardController dashboardController(DashboardService dashboardService, CustomerIdentity customerIdentity,
                                                   AuthenticationManager authenticationManager,
                                                   AuthorizationManager authorizationManager) {
        return new DashboardController(dashboardService, customerIdentity, authenticationManager, authorizationManager);
    }
}
