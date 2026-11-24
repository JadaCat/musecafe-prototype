package com.musecafe.config;

import com.musecafe.menu.controller.MenuController;
import com.musecafe.menu.repository.MenuCategoryRepository;
import com.musecafe.menu.repository.MenuItemRepository;
import com.musecafe.menu.repository.jdbc.JdbcMenuCategoryRepository;
import com.musecafe.menu.repository.jdbc.JdbcMenuItemRepository;
import com.musecafe.menu.service.MenuService;
import com.musecafe.menu.service.MenuServiceImpl;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.transaction.JdbcTransactionManager;
import com.musecafe.middleware.transaction.TransactionalJdbcExecutor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Milestone 2 (P2): wires the existing FC-02 menu classes with their existing constructors and the new JDBC
 * repositories, and the development-only sample menu.
 */
@Configuration(proxyBeanMethods = false)
public class MenuModuleConfiguration {

    @Bean
    public MenuCategoryRepository menuCategoryRepository(TransactionalJdbcExecutor transactionalJdbcExecutor) {
        return new JdbcMenuCategoryRepository(transactionalJdbcExecutor);
    }

    @Bean
    public MenuItemRepository menuItemRepository(TransactionalJdbcExecutor transactionalJdbcExecutor) {
        return new JdbcMenuItemRepository(transactionalJdbcExecutor);
    }

    @Bean
    public MenuService menuService(MenuCategoryRepository menuCategoryRepository, MenuItemRepository menuItemRepository,
                                   JdbcTransactionManager museCafeTransactionManager, AuditLogger auditLogger) {
        return new MenuServiceImpl(menuCategoryRepository, menuItemRepository, museCafeTransactionManager, auditLogger);
    }

    @Bean
    public MenuController menuController(MenuService menuService, AuthenticationManager authenticationManager,
                                         AuthorizationManager authorizationManager) {
        return new MenuController(menuService, authenticationManager, authorizationManager);
    }

    /** Development-only sample menu; never created unless the property is explicitly true. */
    @Bean
    @ConditionalOnProperty(name = "musecafe.sample-data.enabled", havingValue = "true")
    public SampleMenuData sampleMenuData(MenuService menuService, MenuCategoryRepository menuCategoryRepository,
                                         JdbcTransactionManager museCafeTransactionManager) {
        return new SampleMenuData(menuService, menuCategoryRepository, museCafeTransactionManager);
    }
}
