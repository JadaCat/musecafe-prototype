package com.musecafe.config;

import com.musecafe.account.controller.CustomerIdentity;
import com.musecafe.cart.service.CartService;
import com.musecafe.menu.service.MenuService;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.transaction.JdbcTransactionManager;
import com.musecafe.middleware.transaction.TransactionalJdbcExecutor;
import com.musecafe.order.controller.OrderController;
import com.musecafe.order.repository.OrderRepository;
import com.musecafe.order.repository.jdbc.JdbcOrderRepository;
import com.musecafe.order.service.OrderService;
import com.musecafe.order.service.OrderServiceImpl;
import com.musecafe.payment.service.PaymentService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Milestone 2 (P5): wires the order module. Routes are in {@link WebApiConfiguration}. */
@Configuration(proxyBeanMethods = false)
public class OrderModuleConfiguration {

    @Bean
    public OrderRepository orderRepository(TransactionalJdbcExecutor transactionalJdbcExecutor) {
        return new JdbcOrderRepository(transactionalJdbcExecutor);
    }

    @Bean
    public OrderService orderService(OrderRepository orderRepository, CartService cartService, MenuService menuService,
                                     PaymentService paymentService, JdbcTransactionManager museCafeTransactionManager) {
        return new OrderServiceImpl(orderRepository, cartService, menuService, paymentService,
                museCafeTransactionManager);
    }

    @Bean
    public OrderController orderController(OrderService orderService, CustomerIdentity customerIdentity,
                                           AuthenticationManager authenticationManager,
                                           AuthorizationManager authorizationManager) {
        return new OrderController(orderService, customerIdentity, authenticationManager, authorizationManager);
    }
}
