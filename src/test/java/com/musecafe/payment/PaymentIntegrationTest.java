package com.musecafe.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.common.Money;
import com.musecafe.common.PayableType;
import com.musecafe.common.ValidationException;
import com.musecafe.middleware.payment.CardTokens;
import com.musecafe.middleware.payment.PaymentProcessor;
import com.musecafe.middleware.payment.StubCardPaymentProcessor;
import com.musecafe.middleware.transaction.JdbcTransactionManager;
import com.musecafe.payment.model.Payment;
import com.musecafe.payment.model.PaymentStatus;
import com.musecafe.payment.repository.PaymentRepository;
import com.musecafe.payment.repository.jdbc.JdbcPaymentRepository;
import com.musecafe.payment.service.PaymentRequest;
import com.musecafe.payment.service.PaymentResult;
import com.musecafe.payment.service.PaymentService;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** The Spring-wired payment module (P4) on the isolated in-memory test database. */
@SpringBootTest
class PaymentIntegrationTest {

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentProcessor paymentProcessor;

    @Autowired
    private JdbcTransactionManager transactionManager;

    private static PaymentRequest order(String amount) {
        return new PaymentRequest(UUID.randomUUID(), PayableType.ORDER, Money.of(new BigDecimal(amount)), "Order");
    }

    @Test
    void theModuleIsWiredWithTheJdbcRepositoryAndTheSimulatedProcessor() {
        assertInstanceOf(JdbcPaymentRepository.class, paymentRepository);
        assertInstanceOf(StubCardPaymentProcessor.class, paymentProcessor, "no real payment processing");
    }

    @Test
    void deterministicOutcomesArePersisted() {
        PaymentResult approved = paymentService.processCardPayment(order("4.50"), "tok_visa");
        PaymentResult declined = paymentService.processCardPayment(order("4.50"), CardTokens.DECLINE);
        PaymentResult unknown = paymentService.processCardPayment(order("4.50"), CardTokens.ERROR);

        assertEquals(PaymentStatus.COMPLETED, approved.getStatus());
        assertEquals(PaymentStatus.FAILED, declined.getStatus());
        assertEquals(PaymentStatus.PENDING, unknown.getStatus());

        Payment stored = paymentRepository.findById(approved.getPaymentId()).orElseThrow();
        assertEquals(PaymentStatus.COMPLETED, stored.getStatus());
        assertTrue(stored.getReceipt().isPresent());
        assertEquals(stored.getReceipt().orElseThrow().getReceiptNumber(),
                paymentService.getReceipt(approved.getPaymentId()).getReceiptNumber());
        assertEquals(PaymentStatus.FAILED, paymentRepository.findById(declined.getPaymentId()).orElseThrow().getStatus());
        assertEquals(PaymentStatus.PENDING, paymentRepository.findById(unknown.getPaymentId()).orElseThrow().getStatus());
        assertTrue(!transactionManager.isTransactionActive());
    }

    @Test
    void cardNumbersAreRejected() {
        assertThrows(ValidationException.class, () -> paymentService.processCardPayment(order("4.50"), "4242424242424242"));
    }
}
