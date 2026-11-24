package com.musecafe.config;

import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.middleware.payment.PaymentProcessor;
import com.musecafe.middleware.payment.StubCardPaymentProcessor;
import com.musecafe.middleware.transaction.JdbcTransactionManager;
import com.musecafe.middleware.transaction.TransactionalJdbcExecutor;
import com.musecafe.payment.repository.PaymentRepository;
import com.musecafe.payment.repository.jdbc.JdbcPaymentRepository;
import com.musecafe.payment.service.PaymentService;
import com.musecafe.payment.service.PaymentServiceImpl;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Milestone 2 (P4): wires the existing FC-04 payment classes with their existing constructors, the new JDBC
 * repository and the simulated card processor (no real payment processing; approved scope).
 * <p>
 * {@code PaymentController} (staff-only actions) is not wired or routed: the customer journey reaches payments only
 * through checkout (P5).
 */
@Configuration(proxyBeanMethods = false)
public class PaymentModuleConfiguration {

    @Bean
    public PaymentRepository paymentRepository(TransactionalJdbcExecutor transactionalJdbcExecutor) {
        return new JdbcPaymentRepository(transactionalJdbcExecutor);
    }

    /** Simulated processor: tok_decline is declined, tok_error has an unknown outcome, other tokens are approved. */
    @Bean
    public PaymentProcessor paymentProcessor() {
        return new StubCardPaymentProcessor();
    }

    @Bean
    public PaymentService paymentService(PaymentRepository paymentRepository, PaymentProcessor paymentProcessor,
                                         JdbcTransactionManager museCafeTransactionManager, AuditLogger auditLogger) {
        return new PaymentServiceImpl(paymentRepository, paymentProcessor, museCafeTransactionManager, auditLogger);
    }
}
