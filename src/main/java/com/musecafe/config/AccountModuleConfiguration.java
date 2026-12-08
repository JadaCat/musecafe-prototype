package com.musecafe.config;

import com.musecafe.account.repository.UserAccountRepository;
import com.musecafe.account.service.AccountCredentialVerifier;
import com.musecafe.account.service.AccountService;
import com.musecafe.account.service.AccountServiceImpl;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.middleware.audit.DefaultAuditLogger;
import com.musecafe.middleware.data.DatabaseConnection;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.CredentialVerifier;
import com.musecafe.middleware.security.DefaultPasswordHasher;
import com.musecafe.middleware.security.PasswordHasher;
import com.musecafe.middleware.security.SessionManager;
import com.musecafe.middleware.transaction.JdbcTransactionManager;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Milestone 1 wiring of FC-01 (User &amp; Account Management) and the middleware it needs, using the existing
 * constructors unchanged. HTTP routing of the controllers is not part of Milestone 1.
 */
@Configuration(proxyBeanMethods = false)
public class AccountModuleConfiguration {

    @Bean
    public PasswordHasher passwordHasher() {
        return new DefaultPasswordHasher();
    }

    @Bean
    public SessionManager sessionManager(@Value("${musecafe.session.duration:PT30M}") String sessionDuration) {
        return new SessionManager(Duration.parse(sessionDuration));
    }

    /** PH-05/PH-06 still apply: entries are logged, not persisted. */
    @Bean
    public AuditLogger auditLogger(DatabaseConnection databaseConnection) {
        return new DefaultAuditLogger(databaseConnection);
    }

    @Bean
    public AccountService accountService(UserAccountRepository userAccountRepository, PasswordHasher passwordHasher,
                                         SessionManager sessionManager, JdbcTransactionManager museCafeTransactionManager,
                                         AuditLogger auditLogger) {
        return new AccountServiceImpl(userAccountRepository, passwordHasher, sessionManager,
                museCafeTransactionManager, auditLogger);
    }

    @Bean
    public CredentialVerifier credentialVerifier(UserAccountRepository userAccountRepository, PasswordHasher passwordHasher) {
        return new AccountCredentialVerifier(userAccountRepository, passwordHasher);
    }

    @Bean
    public AuthenticationManager authenticationManager(CredentialVerifier credentialVerifier, SessionManager sessionManager,
                                                       AuditLogger auditLogger) {
        return new AuthenticationManager(credentialVerifier, sessionManager, auditLogger);
    }
}
