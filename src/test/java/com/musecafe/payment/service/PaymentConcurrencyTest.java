package com.musecafe.payment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.common.Money;
import com.musecafe.common.PayableType;
import com.musecafe.middleware.audit.AuditEntry;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.middleware.payment.CardTokens;
import com.musecafe.payment.model.Payment;
import com.musecafe.payment.model.PaymentMethodType;
import com.musecafe.payment.model.PaymentStatus;
import com.musecafe.payment.repository.PaymentConflictException;
import com.musecafe.payment.repository.PaymentRepository;
import com.musecafe.payment.repository.jdbc.JdbcPaymentRepository;
import com.musecafe.support.TestDatabase;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * PH-14 under real concurrency: two requests race on the same payable or payment, each on its own thread and
 * transaction, against one H2 database. In every case exactly one wins and the stored state stays consistent.
 */
class PaymentConcurrencyTest {

    /** Delegates to the JDBC repository; can hold both racers at a barrier right after their logical checks. */
    static final class RacingRepository implements PaymentRepository {
        private final PaymentRepository delegate;
        volatile CyclicBarrier afterOpenCheck;
        /** The thread that is held after its checks until {@code release} opens; {@code reached} signals arrival. */
        volatile Thread heldThread;
        final java.util.concurrent.CountDownLatch reached = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);

        RacingRepository(PaymentRepository delegate) {
            this.delegate = delegate;
        }

        @Override
        public Optional<Payment> findOpenByPayable(UUID payableId, PayableType payableType) {
            Optional<Payment> result = delegate.findOpenByPayable(payableId, payableType);
            if (Thread.currentThread() == heldThread) {
                reached.countDown();
                try {
                    if (!release.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("not released");
                    }
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
            CyclicBarrier barrier = afterOpenCheck;
            if (barrier != null) {
                try {
                    barrier.await(10, TimeUnit.SECONDS);       // both racers have passed the check
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
            return result;
        }

        @Override
        public Payment save(Payment entity) {
            return delegate.save(entity);
        }

        @Override
        public Optional<Payment> findById(UUID id) {
            return delegate.findById(id);
        }

        @Override
        public List<Payment> findAll() {
            return delegate.findAll();
        }

        @Override
        public boolean existsById(UUID id) {
            return delegate.existsById(id);
        }

        @Override
        public List<Payment> findByPayable(UUID payableId, PayableType payableType) {
            return delegate.findByPayable(payableId, payableType);
        }

        @Override
        public Optional<Payment> findSuccessfulByPayable(UUID payableId, PayableType payableType) {
            return delegate.findSuccessfulByPayable(payableId, payableType);
        }

        @Override
        public List<Payment> findCompletedBetween(LocalDateTime from, LocalDateTime to) {
            return delegate.findCompletedBetween(from, to);
        }

        @Override
        public List<Payment> findOpenByMethodOlderThan(PaymentMethodType methodType, LocalDateTime olderThan) {
            return delegate.findOpenByMethodOlderThan(methodType, olderThan);
        }
    }

    private static final AuditLogger NO_AUDIT = new AuditLogger() {
        @Override
        public void record(AuditEntry entry) {
        }

        @Override
        public List<AuditEntry> findByTarget(String targetType, UUID targetId) {
            return List.of();
        }
    };
    private static final UUID STAFF = UUID.randomUUID();

    private final TestDatabase db = new TestDatabase();
    private final JdbcPaymentRepository jdbcRepository = new JdbcPaymentRepository(db.executor());
    private final RacingRepository repository = new RacingRepository(jdbcRepository);
    private final PaymentServicePersistenceTest.SpyProcessor processor =
            new PaymentServicePersistenceTest.SpyProcessor(db.transactionManager());
    private final PaymentServiceImpl service =
            new PaymentServiceImpl(repository, processor, db.transactionManager(), NO_AUDIT);
    private final ExecutorService pool = Executors.newFixedThreadPool(2);

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
        db.transactionManager().rollbackActiveTransaction();
        db.close();
    }

    private static Money money(String amount) {
        return Money.of(new BigDecimal(amount));
    }

    private static PaymentRequest order(UUID orderId, String amount) {
        return new PaymentRequest(orderId, PayableType.ORDER, money(amount), "Order " + orderId);
    }

    /** Runs both tasks at once and returns their outcomes: the result, or the exception thrown. */
    private List<Object> race(Callable<?> first, Callable<?> second) throws Exception {
        List<Future<?>> futures = List.of(pool.submit(first), pool.submit(second));
        List<Object> outcomes = new ArrayList<>();
        for (Future<?> future : futures) {
            try {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            } catch (java.util.concurrent.ExecutionException e) {
                outcomes.add(e.getCause());
            }
        }
        return outcomes;
    }

    private static long successes(List<Object> outcomes) {
        return outcomes.stream().filter(o -> !(o instanceof Throwable)).count();
    }

    private static Throwable failure(List<Object> outcomes) {
        return (Throwable) outcomes.stream().filter(o -> o instanceof Throwable).findFirst().orElseThrow();
    }

    @Test
    void twoSimultaneousCardPaymentsForOneOrderCreateExactlyOnePaymentAndOneProcessorCall() throws Exception {
        UUID orderId = UUID.randomUUID();
        repository.afterOpenCheck = new CyclicBarrier(2);     // both pass "no open or successful payment" first

        List<Object> outcomes = race(() -> service.processCardPayment(order(orderId, "9.00"), "tok_visa"),
                () -> service.processCardPayment(order(orderId, "9.00"), "tok_visa"));
        repository.afterOpenCheck = null;

        assertEquals(1, successes(outcomes), "exactly one request wins: " + outcomes);
        Throwable lost = failure(outcomes);
        assertInstanceOf(PaymentConflictException.class, lost, "the database rejects the second attempt");
        // Depending on timing the winner is still PENDING or already COMPLETED when the loser inserts.
        assertTrue(lost.getMessage().contains("already has an open payment")
                || lost.getMessage().contains("has already been paid"), lost.getMessage());
        assertEquals(1, processor.tokens.size(), "the losing request never reached the processor");
        List<PaymentResult> history = service.getPaymentHistory(orderId, PayableType.ORDER);
        assertEquals(1, history.size());
        assertEquals(PaymentStatus.COMPLETED, history.get(0).getStatus());
    }

    /**
     * Regression (found while running the P3 suite): a second attempt that passed the service's "no open or
     * successful payment" check, but was delayed until the first attempt had COMPLETED, was then inserted as a new
     * PENDING attempt (neither "one open" nor "one successful" was violated) and sent to the processor: a second
     * charge for a paid order. The database now allows only one active (pending or successful) payment per payable,
     * so the delayed attempt is rejected before the processor is called.
     */
    @Test
    void aDelayedSecondAttemptForAnOrderPaidInTheMeantimeNeverReachesTheProcessor() throws Exception {
        UUID orderId = UUID.randomUUID();
        Future<PaymentResult> delayed = pool.submit(() -> {
            repository.heldThread = Thread.currentThread();      // held right after its checks passed
            return service.processCardPayment(order(orderId, "9.00"), "tok_visa");
        });
        assertTrue(repository.reached.await(10, TimeUnit.SECONDS));

        PaymentResult first = service.processCardPayment(order(orderId, "9.00"), "tok_visa");   // completes fully
        assertEquals(PaymentStatus.COMPLETED, first.getStatus());
        repository.release.countDown();

        java.util.concurrent.ExecutionException e = org.junit.jupiter.api.Assertions.assertThrows(
                java.util.concurrent.ExecutionException.class, () -> delayed.get(30, TimeUnit.SECONDS));
        assertInstanceOf(PaymentConflictException.class, e.getCause());
        assertTrue(e.getCause().getMessage().contains("has already been paid"), e.getCause().getMessage());
        assertEquals(1, processor.tokens.size(), "the delayed attempt never reached the processor");
        assertEquals(1, service.getPaymentHistory(orderId, PayableType.ORDER).size());
    }

    @Test
    void twoSimultaneousResolutionsOfAnUnknownOutcomeApplyExactlyOne() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID paymentId = service.processCardPayment(order(orderId, "7.00"), CardTokens.ERROR).getPaymentId();

        List<Object> outcomes = race(
                () -> service.resolvePendingCardPayment(paymentId, true, "STUB-AUTH-MANUAL", STAFF),
                () -> service.resolvePendingCardPayment(paymentId, false, null, STAFF));

        assertEquals(1, successes(outcomes), "exactly one resolution applies: " + outcomes);
        assertInstanceOf(IllegalStateException.class, failure(outcomes), "the other sees it already resolved");
        PaymentResult winner = (PaymentResult) outcomes.stream().filter(o -> o instanceof PaymentResult)
                .findFirst().orElseThrow();
        Payment stored = jdbcRepository.findById(paymentId).orElseThrow();
        assertEquals(winner.getStatus(), stored.getStatus(), "the stored outcome is the winner's");
        assertEquals(stored.getStatus() == PaymentStatus.COMPLETED, stored.getReceipt().isPresent());
    }

    @Test
    void twoSimultaneousRefundsCannotTogetherExceedTheAmount() throws Exception {
        UUID paymentId = service.processCardPayment(order(UUID.randomUUID(), "10.00"), "tok_visa").getPaymentId();

        List<Object> outcomes = race(() -> service.requestRefund(paymentId, money("6.00"), "First", STAFF),
                () -> service.requestRefund(paymentId, money("6.00"), "Second", STAFF));

        assertEquals(1, successes(outcomes), "the row lock serialises the two requests: " + outcomes);
        assertEquals(money("4.00"), jdbcRepository.findById(paymentId).orElseThrow().getRefundableBalance());
        assertEquals(1, jdbcRepository.findById(paymentId).orElseThrow().getRefunds().size());
    }

    @Test
    void aManualResolutionDuringTheProcessorCallIsNeverOverwritten() throws Exception {
        UUID orderId = UUID.randomUUID();
        // While the processor is "thinking" (no transaction open), a manager declines the pending payment.
        processor.beforeAnswer = () -> {
            UUID pendingId = jdbcRepository.findOpenByPayable(orderId, PayableType.ORDER).orElseThrow().getId();
            try {
                pool.submit(() -> service.resolvePendingCardPayment(pendingId, false, null, STAFF))
                        .get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };

        PaymentResult result = service.processCardPayment(order(orderId, "5.00"), "tok_visa");   // processor approves

        assertEquals(PaymentStatus.FAILED, result.getStatus(), "the stored manual outcome is returned");
        Payment stored = jdbcRepository.findById(result.getPaymentId()).orElseThrow();
        assertEquals(PaymentStatus.FAILED, stored.getStatus(), "the later processor approval did not overwrite it");
        assertTrue(stored.getReceipt().isEmpty());
    }
}
