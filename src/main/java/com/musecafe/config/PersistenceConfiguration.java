package com.musecafe.config;

import com.musecafe.account.repository.UserAccountRepository;
import com.musecafe.account.repository.jdbc.JdbcUserAccountRepository;
import com.musecafe.middleware.data.DatabaseConnection;
import com.musecafe.middleware.transaction.JdbcTransactionManager;
import com.musecafe.middleware.transaction.TransactionalJdbcExecutor;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Milestone 1 persistence wiring. The Spring Boot connection pool supplies connections to {@link DatabaseConnection};
 * the custom {@link JdbcTransactionManager} is the only component that takes connections from it, and repositories
 * reach the database only through {@link TransactionalJdbcExecutor}.
 * <p>
 * Bean names avoid {@code transactionManager}, which Spring Boot reserves for its own (unused) JDBC transaction manager.
 */
@Configuration(proxyBeanMethods = false)
public class PersistenceConfiguration {

    @Bean
    public DatabaseConnection databaseConnection(DataSource dataSource) {
        return new DatabaseConnection(dataSource);
    }

    @Bean
    public JdbcTransactionManager museCafeTransactionManager(DatabaseConnection databaseConnection) {
        return new JdbcTransactionManager(databaseConnection);
    }

    @Bean
    public TransactionalJdbcExecutor transactionalJdbcExecutor(JdbcTransactionManager museCafeTransactionManager) {
        return new TransactionalJdbcExecutor(museCafeTransactionManager);
    }

    @Bean
    public UserAccountRepository userAccountRepository(TransactionalJdbcExecutor transactionalJdbcExecutor) {
        return new JdbcUserAccountRepository(transactionalJdbcExecutor);
    }
}
