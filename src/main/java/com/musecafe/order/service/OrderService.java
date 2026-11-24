package com.musecafe.order.service;

import java.util.List;
import java.util.UUID;

/**
 * Orders and checkout (Milestone 2 P5). Every operation is for the given customer; the caller (the controller) takes
 * the customer id from the authenticated session. Another customer's order is reported as not found.
 */
public interface OrderService {

    /**
     * Places an order from the customer's open cart and pays it with the simulated card processor. Idempotent per
     * (customer, idempotency key): a repeat returns the existing order, never creates a second order or payment, and
     * starts a payment only if that order never had a payment attempt (recovery after an interruption).
     *
     * @throws com.musecafe.common.ValidationException   for a missing or invalid idempotency key or card token
     * @throws com.musecafe.cart.service.EmptyCartException if there is nothing to check out
     * @throws ItemsUnavailableException                 if an item can no longer be ordered (nothing changes)
     */
    OrderView checkout(UUID customerId, String idempotencyKey, String cardToken);

    /**
     * A new payment attempt for an unpaid order after a confirmed decline (or if no attempt was ever made).
     *
     * @throws com.musecafe.common.NotFoundException if the order does not exist or belongs to another customer
     * @throws IllegalStateException                 if the order is already paid, or a payment outcome is still pending
     */
    OrderView retryPayment(UUID customerId, UUID orderId, String cardToken);

    /** @throws com.musecafe.common.NotFoundException if the order does not exist or belongs to another customer */
    OrderView getOrder(UUID customerId, UUID orderId);

    /** The customer's orders, newest first. */
    List<OrderView> listOrders(UUID customerId);

    /**
     * The customer's {@code limit} most recent orders, newest first, reconciled with their payments exactly as
     * {@link #listOrders} does (only those orders are reconciled and read). Used by the dashboard (P6).
     *
     * @throws com.musecafe.common.ValidationException if {@code limit} is below 1
     */
    List<OrderView> listRecentOrders(UUID customerId, int limit);
}
