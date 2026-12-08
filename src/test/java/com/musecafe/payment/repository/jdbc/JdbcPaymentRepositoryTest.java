package com.musecafe.payment.repository.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.common.Money;
import com.musecafe.common.PayableType;
import com.musecafe.middleware.transaction.Transaction;
import com.musecafe.payment.model.CardPayment;
import com.musecafe.payment.model.CounterPayment;
import com.musecafe.payment.model.Payment;
import com.musecafe.payment.model.PaymentMethodType;
import com.musecafe.payment.model.PaymentStatus;
import com.musecafe.payment.model.Refund;
import com.musecafe.payment.model.RefundStatus;
import com.musecafe.payment.repository.PaymentConflictException;
import com.musecafe.support.TestDatabase;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** {@link JdbcPaymentRepository} on a private in-memory H2 database initialised from the production schema.sql. */
class JdbcPaymentRepositoryTest {

    private static final UUID STAFF = UUID.randomUUID();

    private final TestDatabase db = new TestDatabase();
    private final JdbcPaymentRepository repository = new JdbcPaymentRepository(db.executor());

    @AfterEach
    void tearDown() {
        db.transactionManager().rollbackActiveTransaction();
        db.close();
    }

    private static Money money(String amount) {
        return Money.of(new BigDecimal(amount));
    }

    private static CardPayment card(UUID payableId, String amount) {
        return new CardPayment(payableId, PayableType.ORDER, money(amount), "Order " + payableId);
    }

    private CardPayment approvedCard(UUID payableId, String amount, String receiptNumber) {
        CardPayment payment = (CardPayment) repository.save(card(payableId, amount));
        CardPayment loaded = (CardPayment) repository.findById(payment.getId()).orElseThrow();
        loaded.applyProcessorResponse(true, "STUB-AUTH-" + UUID.randomUUID(), "Approved (simulated)");
        loaded.issueReceipt(receiptNumber);
        return (CardPayment) repository.save(loaded);
    }

    @Test
    void cardPaymentWithReceiptAndRefundsRoundTrips() {
        UUID order = UUID.randomUUID();
        CardPayment saved = approvedCard(order, "12.50", "MC-20260301-AAAA0001");
        Payment loaded = repository.findById(saved.getId()).orElseThrow();
        Refund partial = loaded.requestRefund(money("2.50"), "Wrong milk", STAFF);
        repository.save(loaded);
        loaded = repository.findById(saved.getId()).orElseThrow();
        loaded.recordRefundProcessed(partial.getId(), STAFF, "STUB-REFUND-1");
        Refund second = loaded.requestRefund(money("1.00"), "Late", STAFF);
        repository.save(loaded);

        CardPayment reloaded = assertInstanceOf(CardPayment.class, repository.findById(saved.getId()).orElseThrow());
        assertNotSame(loaded, reloaded);
        assertEquals(order, reloaded.getPayableId());
        assertEquals(PayableType.ORDER, reloaded.getPayableType());
        assertEquals("12.50", reloaded.getAmount().getAmount().toPlainString());
        assertEquals(PaymentStatus.PARTIALLY_REFUNDED, reloaded.getStatus());
        assertEquals(saved.getCompletedAt(), reloaded.getCompletedAt());
        assertEquals(saved.getProcessorReference(), reloaded.getProcessorReference());
        assertEquals("Approved (simulated)", reloaded.getProcessorMessage());
        assertEquals("MC-20260301-AAAA0001", reloaded.getReceipt().orElseThrow().getReceiptNumber());
        assertEquals(saved.getReceipt().orElseThrow().getIssuedAt(), reloaded.getReceipt().orElseThrow().getIssuedAt());
        assertEquals(PaymentMethodType.CARD, reloaded.getReceipt().orElseThrow().getMethodType());
        assertEquals(List.of(partial.getId(), second.getId()), reloaded.getRefunds().stream().map(Refund::getId).toList());
        Refund processed = reloaded.findRefund(partial.getId()).orElseThrow();
        assertEquals(RefundStatus.PROCESSED, processed.getStatus());
        assertEquals("STUB-REFUND-1", processed.getProcessorReference());
        assertEquals(STAFF, processed.getProcessedByAccountId());
        assertEquals("Wrong milk", processed.getReason());
        assertEquals(RefundStatus.REQUESTED, reloaded.findRefund(second.getId()).orElseThrow().getStatus());
        assertEquals(money("2.50"), reloaded.getRefundedTotal());
        assertEquals(money("9.00"), reloaded.getRefundableBalance());
        assertEquals(saved.getCreatedAt(), reloaded.getCreatedAt(), "nanosecond timestamps round-trip");
    }

    @Test
    void counterPaymentRoundTripsWithItsConfirmation() {
        UUID order = UUID.randomUUID();
        CounterPayment counter = (CounterPayment) repository.save(
                new CounterPayment(order, PayableType.ORDER, money("4.00"), "Counter"));
        CounterPayment loaded = (CounterPayment) repository.findById(counter.getId()).orElseThrow();
        loaded.confirm(STAFF);
        loaded.issueReceipt("MC-20260301-CCCC0001");
        repository.save(loaded);

        CounterPayment reloaded = assertInstanceOf(CounterPayment.class, repository.findById(counter.getId()).orElseThrow());
        assertEquals(PaymentStatus.COMPLETED, reloaded.getStatus());
        assertEquals(STAFF, reloaded.getConfirmedByAccountId());
        assertEquals(loaded.getConfirmedAt(), reloaded.getConfirmedAt());
        assertEquals(PaymentMethodType.COUNTER, reloaded.getReceipt().orElseThrow().getMethodType());
    }

    @Test
    void findersFollowTheContract() {
        UUID order = UUID.randomUUID();
        CardPayment declined = (CardPayment) repository.save(card(order, "5.00"));
        Payment d = repository.findById(declined.getId()).orElseThrow();
        ((CardPayment) d).applyProcessorResponse(false, null, "Declined");
        repository.save(d);
        CardPayment paid = approvedCard(order, "5.00", "MC-20260301-FIND0001");
        UUID otherOrder = UUID.randomUUID();
        CardPayment open = (CardPayment) repository.save(card(otherOrder, "7.00"));

        assertEquals(List.of(declined.getId(), paid.getId()),
                repository.findByPayable(order, PayableType.ORDER).stream().map(Payment::getId).toList());
        assertTrue(repository.findByPayable(order, PayableType.RESERVATION).isEmpty(), "payable type is part of the key");
        assertTrue(repository.findOpenByPayable(order, PayableType.ORDER).isEmpty());
        assertEquals(open.getId(), repository.findOpenByPayable(otherOrder, PayableType.ORDER).orElseThrow().getId());
        assertEquals(paid.getId(), repository.findSuccessfulByPayable(order, PayableType.ORDER).orElseThrow().getId());

        LocalDateTime completed = paid.getCompletedAt();
        assertEquals(List.of(paid.getId()), repository.findCompletedBetween(completed, completed.plusNanos(1))
                .stream().map(Payment::getId).toList(), "[from, to) includes from");
        assertTrue(repository.findCompletedBetween(completed.minusDays(1), completed).isEmpty(), "excludes to");
        assertEquals(List.of(open.getId()), repository.findOpenByMethodOlderThan(PaymentMethodType.CARD,
                LocalDateTime.now().plusSeconds(1)).stream().map(Payment::getId).toList());
        assertTrue(repository.findOpenByMethodOlderThan(PaymentMethodType.COUNTER,
                LocalDateTime.now().plusSeconds(1)).isEmpty());
        assertEquals(3, repository.findAll().size());
        assertTrue(repository.existsById(paid.getId()));
        assertFalse(repository.existsById(UUID.randomUUID()));
    }

    @Test
    void theDatabaseAllowsOneActivePaymentPerPayableAndUniqueReceipts() {
        UUID order = UUID.randomUUID();
        CardPayment first = (CardPayment) repository.save(card(order, "5.00"));
        PaymentConflictException open = assertThrows(PaymentConflictException.class,
                () -> repository.save(card(order, "5.00")));
        assertTrue(open.getMessage().contains("already has an open payment"), open.getMessage());
        repository.save(new CardPayment(order, PayableType.RESERVATION, money("5.00"), "same id, other type"));

        Payment declined = repository.findById(first.getId()).orElseThrow();
        ((CardPayment) declined).applyProcessorResponse(false, null, "Declined");
        repository.save(declined);
        repository.save(card(order, "5.00"));                 // after a decline, a new attempt is allowed

        UUID paidOrder = UUID.randomUUID();
        approvedCard(paidOrder, "5.00", "MC-20260301-UNIQ0001");
        PaymentConflictException paid = assertThrows(PaymentConflictException.class,
                () -> repository.save(card(paidOrder, "5.00")),
                "regression: no new PENDING attempt may sit next to a successful payment");
        assertTrue(paid.getMessage().contains("has already been paid"), paid.getMessage());
        assertEquals(1, repository.findByPayable(paidOrder, PayableType.ORDER).size());

        assertThrows(PaymentConflictException.class,
                () -> approvedCard(UUID.randomUUID(), "5.00", "MC-20260301-UNIQ0001"), "receipt numbers are unique");
    }

    @Test
    void aStaleCopyNeverOverwritesTheStoredOutcome() {
        CardPayment pending = (CardPayment) repository.save(card(UUID.randomUUID(), "9.00"));
        CardPayment first = (CardPayment) repository.findById(pending.getId()).orElseThrow();
        CardPayment stale = (CardPayment) repository.findById(pending.getId()).orElseThrow();

        first.applyProcessorResponse(true, "STUB-AUTH-1", "Approved");
        first.issueReceipt("MC-20260301-STAL0001");
        repository.save(first);

        stale.applyProcessorResponse(false, null, "Declined");                 // PENDING -> FAILED on a stale copy
        assertThrows(PaymentConflictException.class, () -> repository.save(stale));
        Payment stored = repository.findById(pending.getId()).orElseThrow();
        assertEquals(PaymentStatus.COMPLETED, stored.getStatus());
        assertEquals("MC-20260301-STAL0001", stored.getReceipt().orElseThrow().getReceiptNumber());

        CardPayment staleBeforeApproval = (CardPayment) repository.save(card(UUID.randomUUID(), "9.00"));
        CardPayment a = (CardPayment) repository.findById(staleBeforeApproval.getId()).orElseThrow();
        CardPayment b = (CardPayment) repository.findById(staleBeforeApproval.getId()).orElseThrow();
        a.applyProcessorResponse(true, "STUB-AUTH-A", "Approved");
        repository.save(a);
        b.applyProcessorResponse(true, "STUB-AUTH-B", "Approved");             // second approval of the same attempt
        assertThrows(PaymentConflictException.class, () -> repository.save(b));
        assertEquals("STUB-AUTH-A",
                ((CardPayment) repository.findById(a.getId()).orElseThrow()).getProcessorReference(),
                "the first recorded outcome stands");
    }

    @Test
    void refundsMoveOnlyFromRequestedAndStaleRefundChangesConflict() {
        CardPayment paid = approvedCard(UUID.randomUUID(), "10.00", "MC-20260301-REFD0001");
        Payment p = repository.findById(paid.getId()).orElseThrow();
        Refund refund = p.requestRefund(money("3.00"), "Spilled", STAFF);
        repository.save(p);

        Payment processor = repository.findById(paid.getId()).orElseThrow();
        Payment rejecter = repository.findById(paid.getId()).orElseThrow();
        processor.recordRefundProcessed(refund.getId(), STAFF, "STUB-REFUND-9");
        repository.save(processor);
        rejecter.rejectRefund(refund.getId(), STAFF, "Not eligible");
        assertThrows(PaymentConflictException.class, () -> repository.save(rejecter));
        assertEquals(RefundStatus.PROCESSED,
                repository.findById(paid.getId()).orElseThrow().findRefund(refund.getId()).orElseThrow().getStatus());

        Payment unaware = repository.findById(paid.getId()).orElseThrow();
        Payment adder = repository.findById(paid.getId()).orElseThrow();
        adder.requestRefund(money("1.00"), "Extra", STAFF);
        repository.save(adder);
        unaware.requestRefund(money("6.00"), "Big", STAFF);                       // unaware of the 1.00 refund
        assertThrows(PaymentConflictException.class, () -> repository.save(unaware));
        assertEquals(money("6.00"), repository.findById(paid.getId()).orElseThrow().getRefundableBalance());
    }

    @Test
    void aConflictInsideATransactionRollsBackEverythingInIt() throws SQLException {
        UUID order = UUID.randomUUID();
        repository.save(card(order, "5.00"));

        Transaction tx = db.transactionManager().begin();
        repository.save(card(UUID.randomUUID(), "1.00"));                       // would be committed with the tx
        assertThrows(PaymentConflictException.class, () -> repository.save(card(order, "5.00")));
        assertThrows(IllegalStateException.class, () -> db.transactionManager().commit(tx),
                "a failed participant makes the whole transaction rollback-only");
        assertEquals(1, countPayments());
    }

    @Test
    void findByIdInsideATransactionLocksThePaymentRow() throws Exception {
        CardPayment pending = (CardPayment) repository.save(card(UUID.randomUUID(), "9.00"));

        Transaction holder = db.transactionManager().begin();
        repository.findById(pending.getId()).orElseThrow();
        CompletableFuture<Void> competitor = CompletableFuture.runAsync(() -> {
            Transaction tx = db.transactionManager().begin();
            Payment p = repository.findById(pending.getId()).orElseThrow();    // waits for the holder
            ((CardPayment) p).applyProcessorResponse(false, null, "Declined");
            repository.save(p);
            db.transactionManager().commit(tx);
        });
        assertThrows(TimeoutException.class, () -> competitor.get(500, TimeUnit.MILLISECONDS));
        db.transactionManager().commit(holder);
        competitor.get(10, TimeUnit.SECONDS);
        assertEquals(PaymentStatus.FAILED, repository.findById(pending.getId()).orElseThrow().getStatus());
    }

    private long countPayments() throws SQLException {
        try (Connection connection = db.rawConnection();
             PreparedStatement ps = connection.prepareStatement("SELECT COUNT(*) FROM PAYMENTS");
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
