package com.musecafe.order.model;

import com.musecafe.common.BaseEntity;
import com.musecafe.common.Money;
import com.musecafe.common.ValidationException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A customer's order (Milestone 2 P5), created from a checked-out cart. Its lines, subtotal and total are fixed when
 * it is placed (no taxes or fees in the prototype, so total = subtotal). Only the payment status changes afterwards,
 * always following the order's payments: AWAITING_PAYMENT ⇄ PAYMENT_PENDING → PAID (PAID is terminal).
 */
public class Order extends BaseEntity {

    private final String orderNumber;
    private final UUID customerId;
    private final UUID cartId;
    private final String idempotencyKey;
    private final List<OrderItem> items;
    private final Money subtotal;
    private final Money total;
    private OrderStatus status;
    private UUID paymentId;
    private LocalDateTime paidAt;

    /**
     * A new order, AWAITING_PAYMENT.
     *
     * @throws ValidationException if there are no lines or the line numbers are not 1..n
     */
    public Order(String orderNumber, UUID customerId, UUID cartId, String idempotencyKey, List<OrderItem> items) {
        this.orderNumber = requireText(orderNumber, "orderNumber");
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.cartId = Objects.requireNonNull(cartId, "cartId");
        this.idempotencyKey = requireText(idempotencyKey, "idempotencyKey");
        this.items = orderedLines(items);
        this.subtotal = this.items.stream().map(OrderItem::getLineTotal).reduce(Money.zero(), Money::add);
        this.total = subtotal;
        this.status = OrderStatus.AWAITING_PAYMENT;
    }

    /**
     * Persistence reconstruction only: a stored order with its identity, lines, totals, status and timestamps.
     *
     * @throws ValidationException if the totals do not match the lines, or the payment fields do not match the status
     */
    public Order(UUID id, String orderNumber, UUID customerId, UUID cartId, String idempotencyKey, List<OrderItem> items,
                 Money subtotal, Money total, OrderStatus status, UUID paymentId, LocalDateTime paidAt,
                 LocalDateTime createdAt, LocalDateTime updatedAt) {
        super(id, createdAt, updatedAt);
        this.orderNumber = requireText(orderNumber, "orderNumber");
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.cartId = Objects.requireNonNull(cartId, "cartId");
        this.idempotencyKey = requireText(idempotencyKey, "idempotencyKey");
        this.items = orderedLines(items);
        Money linesTotal = this.items.stream().map(OrderItem::getLineTotal).reduce(Money.zero(), Money::add);
        if (!linesTotal.equals(subtotal) || !subtotal.equals(total)) {
            throw new ValidationException("Stored order " + id + ": totals do not match its lines");
        }
        this.subtotal = subtotal;
        this.total = total;
        this.status = Objects.requireNonNull(status, "status");
        if ((status == OrderStatus.PAID) != (paymentId != null && paidAt != null)) {
            throw new ValidationException("Stored order " + id + ": payment fields do not match status " + status);
        }
        this.paymentId = paymentId;
        this.paidAt = paidAt;
    }

    /** AWAITING_PAYMENT or PAYMENT_PENDING → PAID with the successful payment. A repeat for the same payment is a no-op. */
    public void markPaid(UUID successfulPaymentId, LocalDateTime paidAt) {
        Objects.requireNonNull(successfulPaymentId, "successfulPaymentId");
        Objects.requireNonNull(paidAt, "paidAt");
        if (status == OrderStatus.PAID) {
            if (!successfulPaymentId.equals(paymentId)) {
                throw new IllegalStateException("Order " + orderNumber + " was already paid by another payment");
            }
            return;
        }
        this.status = OrderStatus.PAID;
        this.paymentId = successfulPaymentId;
        this.paidAt = paidAt;
        markUpdated();
    }

    /** AWAITING_PAYMENT → PAYMENT_PENDING (an attempt's outcome is unknown). */
    public void markPaymentPending() {
        requireNotPaid();
        if (status != OrderStatus.PAYMENT_PENDING) {
            status = OrderStatus.PAYMENT_PENDING;
            markUpdated();
        }
    }

    /** PAYMENT_PENDING → AWAITING_PAYMENT (the pending attempt turned out declined). */
    public void markAwaitingPayment() {
        requireNotPaid();
        if (status != OrderStatus.AWAITING_PAYMENT) {
            status = OrderStatus.AWAITING_PAYMENT;
            markUpdated();
        }
    }

    public boolean isPaid() {
        return status == OrderStatus.PAID;
    }

    public boolean belongsTo(UUID customerId) {
        return this.customerId.equals(customerId);
    }

    public String getOrderNumber() {
        return orderNumber;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getCartId() {
        return cartId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public List<OrderItem> getItems() {
        return items;
    }

    public Money getSubtotal() {
        return subtotal;
    }

    public Money getTotal() {
        return total;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public LocalDateTime getPaidAt() {
        return paidAt;
    }

    /** The time the order was placed. */
    public LocalDateTime getPlacedAt() {
        return getCreatedAt();
    }

    private void requireNotPaid() {
        if (status == OrderStatus.PAID) {
            throw new IllegalStateException("Order " + orderNumber + " has already been paid");
        }
    }

    private static List<OrderItem> orderedLines(List<OrderItem> items) {
        List<OrderItem> lines = new ArrayList<>(Objects.requireNonNull(items, "items"));
        if (lines.isEmpty()) {
            throw new ValidationException("An order needs at least one line");
        }
        lines.sort(Comparator.comparingInt(OrderItem::getLineNumber));
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).getLineNumber() != i + 1) {
                throw new ValidationException("Order line numbers must be 1.." + lines.size());
            }
        }
        return List.copyOf(lines);
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new ValidationException(name + " is required");
        }
        return value;
    }
}
