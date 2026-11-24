package com.musecafe.payment.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.common.Money;
import com.musecafe.common.PayableType;
import com.musecafe.common.ValidationException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Persistence reconstruction keeps the stored payment exactly and rejects states the lifecycle cannot produce. */
class PaymentReconstructionTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 3, 1, 9, 0, 0, 111_222_333);
    private static final LocalDateTime T1 = T0.plusMinutes(1);
    private static final LocalDateTime T2 = T0.plusMinutes(2);
    private static final UUID STAFF = UUID.randomUUID();

    private static Money money(String amount) {
        return Money.of(new BigDecimal(amount));
    }

    private static Payment.StoredState state(PaymentStatus status, LocalDateTime completedAt, List<Refund> refunds,
                                             Receipt receipt) {
        return new Payment.StoredState(UUID.randomUUID(), UUID.randomUUID(), PayableType.ORDER, money("10.00"),
                "Order 1", status, null, completedAt, refunds, receipt, T0, T2);
    }

    @Test
    void cardPaymentWithRefundsAndReceiptIsRebuiltExactly() {
        Refund processed = new Refund(UUID.randomUUID(), money("4.00"), "Cold coffee", RefundStatus.PROCESSED, STAFF,
                STAFF, T2, "STUB-REFUND-1", T1, T2);
        Refund requested = new Refund(UUID.randomUUID(), money("1.00"), "Missing lid", RefundStatus.REQUESTED, STAFF,
                null, null, null, T2, T2);
        Receipt receipt = new Receipt("MC-20260301-ABCDEF12", money("10.00"), PaymentMethodType.CARD, T1);
        Payment.StoredState stored = state(PaymentStatus.PARTIALLY_REFUNDED, T1, List.of(requested, processed), receipt);

        CardPayment card = new CardPayment(stored, "STUB-AUTH-1", "Approved (simulated)");

        assertEquals(stored.id(), card.getId());
        assertEquals(PaymentStatus.PARTIALLY_REFUNDED, card.getStatus());
        assertEquals(T1, card.getCompletedAt());
        assertTrue(card.wasSuccessful());
        assertEquals("STUB-AUTH-1", card.getProcessorReference());
        assertEquals(List.of(processed.getId(), requested.getId()),
                card.getRefunds().stream().map(Refund::getId).toList(), "refunds in creation order");
        assertEquals(money("4.00"), card.getRefundedTotal());
        assertEquals(money("5.00"), card.getRefundableBalance());
        assertEquals("MC-20260301-ABCDEF12", card.getReceipt().orElseThrow().getReceiptNumber());
        assertEquals(T1, card.getReceipt().orElseThrow().getIssuedAt());
        assertEquals(T0, card.getCreatedAt());
        assertEquals(T2, card.getUpdatedAt());

        card.recordRefundProcessed(requested.getId(), STAFF, null);        // behaviour works on rebuilt objects
        assertEquals(PaymentStatus.PARTIALLY_REFUNDED, card.getStatus());
    }

    @Test
    void counterPaymentKeepsItsConfirmation() {
        CounterPayment counter = new CounterPayment(state(PaymentStatus.COMPLETED, T1, List.of(), null), STAFF, T1);
        assertEquals(STAFF, counter.getConfirmedByAccountId());
        assertEquals(T1, counter.getConfirmedAt());
        assertEquals(PaymentMethodType.COUNTER, counter.getMethodType());
    }

    @Test
    void impossibleStoredStatesAreRejected() {
        assertThrows(ValidationException.class,
                () -> new CardPayment(state(PaymentStatus.COMPLETED, null, List.of(), null), "ref", null),
                "completed without completedAt");
        assertThrows(ValidationException.class,
                () -> new CardPayment(state(PaymentStatus.FAILED, T1, List.of(), null), null, null),
                "failed with completedAt");
        Receipt receipt = new Receipt("MC-1", money("10.00"), PaymentMethodType.CARD, T1);
        assertThrows(ValidationException.class,
                () -> new CardPayment(state(PaymentStatus.PENDING, null, List.of(), receipt), null, null),
                "receipt without success");
        Refund refund = new Refund(UUID.randomUUID(), money("11.00"), "Too much", RefundStatus.REQUESTED, STAFF,
                null, null, null, T1, T1);
        assertThrows(ValidationException.class,
                () -> new CardPayment(state(PaymentStatus.COMPLETED, T1, List.of(refund), null), "ref", null),
                "refunds above the amount");
        assertThrows(ValidationException.class,
                () -> new Refund(UUID.randomUUID(), money("1.00"), "x", RefundStatus.PROCESSED, STAFF, null, null,
                        null, T1, T1), "processed refund without processing details");
    }
}
