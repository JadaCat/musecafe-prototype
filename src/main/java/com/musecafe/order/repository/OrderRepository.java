package com.musecafe.order.repository;

import com.musecafe.middleware.data.Repository;
import com.musecafe.order.model.Order;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence contract for orders and their lines (Milestone 2 P5).
 * <ul>
 *   <li>{@code findById} inside an active transaction locks the order row ({@code FOR UPDATE}).</li>
 *   <li>{@code save} inserts a new order with its lines, or updates only the payment status of a stored one; lines
 *       and totals never change. Status changes are conditional on the stored status (PAID is never left).</li>
 *   <li>Database: one order per (customer, idempotency key), one order per cart, unique order numbers. A violation
 *       raises {@link OrderConflictException}.</li>
 * </ul>
 */
public interface OrderRepository extends Repository<Order, UUID> {

    Optional<Order> findByCustomerAndIdempotencyKey(UUID customerId, String idempotencyKey);

    /** The customer's orders, newest first. */
    List<Order> findByCustomer(UUID customerId);
}
