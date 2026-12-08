package com.musecafe.order.service;

import com.musecafe.common.Money;
import com.musecafe.order.model.OrderStatus;
import com.musecafe.payment.model.PaymentStatus;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * An order as the customer sees it (Milestone 2 P5): the prices copied when it was placed, its status, and its latest
 * payment attempt.
 *
 * @param payment         the latest payment attempt, or null if none has been made yet
 * @param canRetryPayment true if a new payment attempt is allowed now (not paid, nothing pending)
 */
public record OrderView(UUID orderId, String orderNumber, OrderStatus status, List<Line> items, Money subtotal,
                        Money total, LocalDateTime placedAt, LocalDateTime paidAt, Payment payment,
                        boolean canRetryPayment) {

    /** One order line, at the price copied when the order was placed. */
    public record Line(int lineNumber, UUID menuItemId, String name, Money unitPrice, int quantity, Money lineTotal) {
    }

    /** A payment attempt; {@code receiptNumber} is set for a successful one. */
    public record Payment(UUID paymentId, PaymentStatus status, String statusReason, String receiptNumber,
                          LocalDateTime attemptedAt, LocalDateTime completedAt) {
    }
}
