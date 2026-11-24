package com.musecafe.config;

import com.musecafe.account.service.AccountService;
import com.musecafe.cart.controller.CartController;
import com.musecafe.cart.repository.CartRepository;
import com.musecafe.cart.repository.jdbc.JdbcCartRepository;
import com.musecafe.cart.service.CartService;
import com.musecafe.cart.service.CartServiceImpl;
import com.musecafe.menu.service.MenuService;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.transaction.JdbcTransactionManager;
import com.musecafe.middleware.transaction.TransactionalJdbcExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Milestone 2 (P3): wires the cart module (repository, service, controller). Routes are in {@link WebApiConfiguration}. */
@Configuration(proxyBeanMethods = false)
public class CartModuleConfiguration {

    @Bean
    public CartRepository cartRepository(TransactionalJdbcExecutor transactionalJdbcExecutor) {
        return new JdbcCartRepository(transactionalJdbcExecutor);
    }

    @Bean
    public CartService cartService(CartRepository cartRepository, MenuService menuService,
                                   JdbcTransactionManager museCafeTransactionManager) {
        return new CartServiceImpl(cartRepository, menuService, museCafeTransactionManager);
    }

    @Bean
    public CartController cartController(CartService cartService, AccountService accountService,
                                         AuthenticationManager authenticationManager,
                                         AuthorizationManager authorizationManager) {
        return new CartController(cartService, accountService, authenticationManager, authorizationManager);
    }
}
