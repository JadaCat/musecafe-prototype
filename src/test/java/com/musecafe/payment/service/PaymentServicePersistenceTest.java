package com.musecafe.payment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.common.MetricSummary;
import com.musecafe.common.Money;
import com.musecafe.common.PayableType;
import com.musecafe.common.ValidationException;
import com.musecafe.middleware.audit.AuditEntry;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.middleware.payment.CardTokens;
import com.musecafe.middleware.payment.PaymentProcessor;
import com.musecafe.middleware.payment.ProcessorRequest;
import com.musecafe.middleware.payment.ProcessorResponse;
import com.musecafe.middleware.payment.StubCardPaymentProcessor;
import com.musecafe.middleware.transaction.JdbcTransactionManager;
import com.musecafe.middleware.transaction.Transaction;
import com.musecafe.payment.model.PaymentMethodType;
import com.musecafe.payment.model.PaymentStatus;
import com.musecafe.payment.model.Receipt;
import com.musecafe.payment.model.RefundStatus;
import com.musecafe.payment.repository.jdbc.JdbcPaymentRepository;
import com.musecafe.support.TestDatabase;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The existing {@link PaymentServiceImpl} on the real JDBC repository, transaction manager and simulated processor. */
class PaymentServicePersistenceTest {

    /** The stub processor, recording each call and whether a database transaction was active at that moment. */
    static final class SpyProcessor implements PaymentProcessor {
        private final PaymentProcessor delegate = new StubCardPaymentProcessor();
        private final JdbcTransactionManager transactionManager;
        final List<String> tokens = new CopyOnWriteArrayList<>();
        final List<Boolean> transactionActiveDuringCall = new CopyOnWriteArrayList<>();
        volatile Runnable beforeAnswer = () -> { };

        SpyProcessor(JdbcTransactionManager transactionManager) {
            this.transactionManager = transactionManager;
        }

        @Override
        public ProcessorResponse authorize(ProcessorRequest request) {
            tokens.add(request.getCardToken());
            transactionActiveDuringCall.add(transactionManager.isTransactionActive());
            beforeAnswer.run();
            return delegate.authorize(request);
        }

        @Override
        public ProcessorResponse refund(UUID refundId, String processorReference, BigDecimal amount) {
            transactionActiveDuringCall.add(transactionManager.isTransactionActive());
            return delegate.refund(refundId, processorReference, amount);
        }
    }

    /** Audit logger whose next record() call can be made to throw an Error. */
    static final class SwitchableAuditLogger implements AuditLogger {
        volatile Error errorNext;
        final List<AuditEntry> entries = new ArrayList<>();

        @Override
        public synchronized void record(AuditEntry entry) {
            if (errorNext != null) {
                Error error = errorNext;
                errorNext = null;
                throw error;
            }
            entries.add(entry);
        }

        @Override
        public List<AuditEntry> findByTarget(String targetType, UUID targetId) {
            return List.of();
        }
    }

    private static final UUID STAFF = UUID.randomUUID();

    private final TestDatabase db = new TestDatabase();
    private final SpyProcessor processor = new SpyProcessor(db.transactionManager());
    private final SwitchableAuditLogger audit = new SwitchableAuditLogger();
    private final PaymentServiceImpl service = new PaymentServiceImpl(new JdbcPaymentRepository(db.executor()),
            processor, db.transactionManager(), audit);

    @AfterEach
    void tearDown() {
        db.transactionManager().rollbackActiveTransaction();
        db.close();
    }

    private static Money money(String amount) {
        return Money.of(new BigDecimal(amount));
    }

    private static PaymentRequest order(UUID orderId, String amount) {
        return new PaymentRequest(orderId, PayableType.ORDER, money(amount), "Order " + orderId);
    }

    @Test
    void approvedCardPaymentIsCompletedWithAReceiptAndPersisted() {
        UUID orderId = UUID.randomUUID();
        PaymentResult result = service.processCardPayment(order(orderId, "12.75"), "tok_visa");

        assertEquals(PaymentStatus.COMPLETED, result.getStatus());
        assertEquals(PaymentMethodType.CARD, result.getMethodType());
        assertEquals(money("12.75"), result.getAmount());
        Receipt receipt = service.getReceipt(result.getPaymentId());
        assertTrue(receipt.getReceiptNumber().matches("MC-\\d{8}-[0-9A-F]{8}"), receipt.getReceiptNumber());
        assertEquals(money("12.75"), receipt.getAmount());
        assertEquals(result.getPaymentId(), service.findSuccessfulPayment(orderId, PayableType.ORDER)
                .orElseThrow().getPaymentId());
        assertTrue(service.findOpenPayment(orderId, PayableType.ORDER).isEmpty());
        assertEquals(List.of(false), processor.transactionActiveDuringCall, "processor never called in a transaction");
        assertFalse(db.transactionManager().isTransactionActive());
    }

    @Test
    void declinedPaymentFailsAndANewAttemptCanSucceed() {
        UUID orderId = UUID.randomUUID();
        PaymentResult declined = service.processCardPayment(order(orderId, "8.00"), CardTokens.DECLINE);
        assertEquals(PaymentStatus.FAILED, declined.getStatus());
        assertThrows(Exception.class, () -> service.getReceipt(declined.getPaymentId()), "no receipt for a decline");

        PaymentResult retry = service.processCardPayment(order(orderId, "8.00"), "tok_visa");
        assertEquals(PaymentStatus.COMPLETED, retry.getStatus());
        assertEquals(List.of(PaymentStatus.FAILED, PaymentStatus.COMPLETED),
                service.getPaymentHistory(orderId, PayableType.ORDER).stream().map(PaymentResult::getStatus).toList());

        assertThrows(IllegalStateException.class,
                () -> service.processCardPayment(order(orderId, "8.00"), "tok_visa"), "an order is paid only once");
        assertEquals(2, processor.tokens.size(), "the processor is not called for an already paid order");
    }

    @Test
    void processorErrorLeavesThePaymentPendingUntilAManagerResolvesIt() {
        UUID orderId = UUID.randomUUID();
        PaymentResult unknown = service.processCardPayment(order(orderId, "6.50"), CardTokens.ERROR);
        assertEquals(PaymentStatus.PENDING, unknown.getStatus(), "outcome unknown: neither approved nor declined");
        assertEquals(unknown.getPaymentId(), service.findOpenPayment(orderId, PayableType.ORDER).orElseThrow().getPaymentId());
        assertThrows(IllegalStateException.class, () -> service.processCardPayment(order(orderId, "6.50"), "tok_visa"),
                "no second attempt while the first is unresolved");
        assertEquals(List.of(unknown.getPaymentId()), service.findStalePendingCardPayments(
                java.time.LocalDateTime.now().plusSeconds(1)).stream().map(PaymentResult::getPaymentId).toList());

        PaymentResult resolved = service.resolvePendingCardPayment(unknown.getPaymentId(), true, "STUB-AUTH-MANUAL", STAFF);
        assertEquals(PaymentStatus.COMPLETED, resolved.getStatus());
        assertTrue(service.getReceipt(unknown.getPaymentId()).getReceiptNumber().startsWith("MC-"));
        assertEquals(resolved.getStatus(),
                service.resolvePendingCardPayment(unknown.getPaymentId(), true, "STUB-AUTH-MANUAL", STAFF).getStatus(),
                "a repeat with the same outcome returns the current result");
        assertThrows(IllegalStateException.class,
                () -> service.resolvePendingCardPayment(unknown.getPaymentId(), false, null, STAFF));
    }

    @Test
    void cardNumbersAreRejectedBeforeAnythingIsRecordedOrSent() throws SQLException {
        UUID orderId = UUID.randomUUID();
        for (String value : List.of("4111111111111111", "4111 1111 1111 1111", "tok_4111111111111111")) {
            ValidationException e = assertThrows(ValidationException.class,
                    () -> service.processCardPayment(order(orderId, "5.00"), value));
            assertFalse(e.getMessage().contains("4111"), "the number is never echoed");
        }
        assertThrows(ValidationException.class, () -> service.processCardPayment(order(orderId, "5.00"), " "));
        assertTrue(processor.tokens.isEmpty(), "the processor never saw a card number");
        assertEquals(0, committedPayments(), "no payment row was created");
    }

    @Test
    void theProcessorIsNeverCalledInsideATransaction() throws SQLException {
        UUID orderId = UUID.randomUUID();
        Transaction outer = db.transactionManager().begin();
        assertThrows(IllegalStateException.class, () -> service.processCardPayment(order(orderId, "5.00"), "tok_visa"));
        db.transactionManager().rollback(outer);
        assertTrue(processor.tokens.isEmpty());
        assertEquals(0, committedPayments());

        service.processCardPayment(order(UUID.randomUUID(), "5.00"), "tok_visa");
        service.processCardPayment(order(UUID.randomUUID(), "5.00"), CardTokens.DECLINE);
        service.processCardPayment(order(UUID.randomUUID(), "5.00"), CardTokens.ERROR);
        assertEquals(List.of(false, false, false), processor.transactionActiveDuringCall);
    }

    @Test
    void counterPaymentAndRefundsFollowTheLifecycle() {
        UUID orderId = UUID.randomUUID();
        PaymentResult counter = service.createCounterPayment(order(orderId, "10.00"));
        assertEquals(PaymentStatus.PENDING, counter.getStatus());
        PaymentResult confirmed = service.confirmCounterPayment(counter.getPaymentId(), orderId, PayableType.ORDER, STAFF);
        assertEquals(PaymentStatus.COMPLETED, confirmed.getStatus());
        assertEquals(PaymentStatus.COMPLETED, service.confirmCounterPayment(counter.getPaymentId(), orderId,
                PayableType.ORDER, STAFF).getStatus(), "a repeat returns the existing result");

        UUID partial = service.requestRefund(counter.getPaymentId(), money("4.00"), "Wrong order", STAFF);
        assertEquals(RefundStatus.PROCESSED, service.processRefund(counter.getPaymentId(), partial, STAFF));
        assertEquals(PaymentStatus.PARTIALLY_REFUNDED, service.getPaymentResult(counter.getPaymentId()).getStatus());
        UUID rejected = service.requestRefund(counter.getPaymentId(), money("6.00"), "Change of mind", STAFF);
        service.rejectRefund(counter.getPaymentId(), rejected, STAFF, "Not eligible");
        assertThrows(ValidationException.class,
                () -> service.requestRefund(counter.getPaymentId(), money("6.01"), "Too much", STAFF));
        UUID rest = service.requestRefund(counter.getPaymentId(), money("6.00"), "Remaining", STAFF);
        service.processRefund(counter.getPaymentId(), rest, STAFF);
        PaymentResult refunded = service.getPaymentResult(counter.getPaymentId());
        assertEquals(PaymentStatus.REFUNDED, refunded.getStatus());
        assertEquals(money("10.00"), refunded.getRefundedTotal());

        PaymentResult card = service.processCardPayment(order(UUID.randomUUID(), "3.00"), "tok_visa");
        UUID cardRefund = service.requestRefund(card.getPaymentId(), money("3.00"), "Cold", STAFF);
        assertEquals(RefundStatus.PROCESSED, service.processRefund(card.getPaymentId(), cardRefund, STAFF));
        assertEquals(PaymentStatus.REFUNDED, service.getPaymentResult(card.getPaymentId()).getStatus());
        assertTrue(processor.transactionActiveDuringCall.stream().noneMatch(Boolean::booleanValue),
                "card refunds also call the processor outside any transaction");

        MetricSummary revenue = service.getRevenueSummary(LocalDate.now(), LocalDate.now());
        assertEquals(0, new BigDecimal("13.00").compareTo(revenue.getMetrics().get("grossCollected")));
        assertEquals(0, new BigDecimal("13.00").compareTo(revenue.getMetrics().get("refundsProcessed")));
    }

    /**
     * Regression (same defect as fixed in AccountServiceImpl and MenuServiceImpl): an {@link Error} inside a payment
     * transaction used to skip the rollback in {@code PaymentServiceImpl.inTransaction}, leaving the transaction bound
     * to the thread; the next call on the thread joined it and was never committed.
     */
    @Test
    void errorInsideAPaymentTransactionRollsBackAndTheNextCallOnTheThreadCommits() throws SQLException {
        StackOverflowError error = new StackOverflowError("simulated");
        audit.errorNext = error;                           // thrown after the payment row was written
        assertSame(error, assertThrows(StackOverflowError.class,
                () -> service.createCounterPayment(order(UUID.randomUUID(), "5.00"))));

        assertFalse(db.transactionManager().isTransactionActive(), "no transaction is left bound to the thread");
        assertEquals(0, committedPayments(), "the failed write was rolled back");

        service.createCounterPayment(order(UUID.randomUUID(), "5.00"));
        assertEquals(1, committedPayments(), "the next call on the same thread commits on its own");
        assertFalse(db.transactionManager().isTransactionActive());
    }

    private long committedPayments() throws SQLException {
        try (Connection connection = db.rawConnection();
             PreparedStatement ps = connection.prepareStatement("SELECT COUNT(*) FROM PAYMENTS");
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
