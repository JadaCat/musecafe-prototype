package com.musecafe.order.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.common.Money;
import com.musecafe.common.ValidationException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Order rules: fixed lines and totals, and the payment status transitions. */
class OrderTest {

    private static Money money(String amount) {
        return Money.of(new BigDecimal(amount));
    }

    private static Order order() {
        return new Order("MC-ORD-1", UUID.randomUUID(), UUID.randomUUID(), "key-1", List.of(
                OrderItem.of(2, UUID.randomUUID(), "Muffin", money("3.50"), 1),
                OrderItem.of(1, UUID.randomUUID(), "Latte", money("4.25"), 2)));
    }

    @Test
    void linesAreOrderedAndTotalsComputed() {
        Order order = order();
        assertEquals(List.of("Latte", "Muffin"), order.getItems().stream().map(OrderItem::getName).toList());
        assertEquals(money("8.50"), order.getItems().get(0).getLineTotal());
        assertEquals(money("12.00"), order.getSubtotal());
        assertEquals(money("12.00"), order.getTotal(), "no taxes or fees");
        assertEquals(OrderStatus.AWAITING_PAYMENT, order.getStatus());
    }

    @Test
    void invalidOrdersAndLinesAreRejected() {
        assertThrows(ValidationException.class,
                () -> new Order("MC-ORD-1", UUID.randomUUID(), UUID.randomUUID(), "k", List.of()));
        assertThrows(ValidationException.class, () -> new Order("MC-ORD-1", UUID.randomUUID(), UUID.randomUUID(), "k",
                List.of(OrderItem.of(2, UUID.randomUUID(), "Latte", money("4.25"), 1))), "line numbers start at 1");
        assertThrows(ValidationException.class,
                () -> new OrderItem(1, UUID.randomUUID(), "Latte", money("4.25"), 2, money("8.00")), "wrong total");
        assertThrows(ValidationException.class, () -> OrderItem.of(1, UUID.randomUUID(), "Latte", money("4.25"), 100));
        assertThrows(ValidationException.class, () -> OrderItem.of(1, UUID.randomUUID(), " ", money("4.25"), 1));
        assertThrows(ValidationException.class, () -> OrderItem.of(1, UUID.randomUUID(), "Free", Money.zero(), 1));
    }

    @Test
    void paymentStatusTransitions() {
        Order order = order();
        order.markPaymentPending();
        assertEquals(OrderStatus.PAYMENT_PENDING, order.getStatus());
        order.markAwaitingPayment();
        assertEquals(OrderStatus.AWAITING_PAYMENT, order.getStatus());

        UUID payment = UUID.randomUUID();
        LocalDateTime paidAt = LocalDateTime.now();
        order.markPaid(payment, paidAt);
        assertTrue(order.isPaid());
        order.markPaid(payment, paidAt);                                    // repeat for the same payment: no-op
        assertThrows(IllegalStateException.class, () -> order.markPaid(UUID.randomUUID(), paidAt));
        assertThrows(IllegalStateException.class, order::markPaymentPending, "PAID is terminal");
        assertThrows(IllegalStateException.class, order::markAwaitingPayment);
    }

    @Test
    void reconstructionChecksTotalsAndPaymentFields() {
        LocalDateTime t = LocalDateTime.now();
        List<OrderItem> lines = List.of(OrderItem.of(1, UUID.randomUUID(), "Latte", money("4.25"), 2));
        assertThrows(ValidationException.class, () -> new Order(UUID.randomUUID(), "MC-ORD-1", UUID.randomUUID(),
                UUID.randomUUID(), "k", lines, money("9.00"), money("9.00"), OrderStatus.AWAITING_PAYMENT, null, null, t, t));
        assertThrows(ValidationException.class, () -> new Order(UUID.randomUUID(), "MC-ORD-1", UUID.randomUUID(),
                UUID.randomUUID(), "k", lines, money("8.50"), money("8.50"), OrderStatus.PAID, null, null, t, t));
        Order paid = new Order(UUID.randomUUID(), "MC-ORD-1", UUID.randomUUID(), UUID.randomUUID(), "k", lines,
                money("8.50"), money("8.50"), OrderStatus.PAID, UUID.randomUUID(), t, t, t);
        assertTrue(paid.isPaid());
    }
}
