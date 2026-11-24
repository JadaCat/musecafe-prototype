package com.musecafe.order.repository;

/**
 * An order write conflicts with the stored state: an order already exists for this customer and Idempotency-Key, or
 * for this cart, or a stale copy tried to change a stored status. Nothing is overwritten; the caller's transaction is
 * rolled back and the caller reloads (409 if it ever reaches a controller).
 */
@SuppressWarnings("serial")
public class OrderConflictException extends IllegalStateException {

    public OrderConflictException(String message) {
        super(message);
    }
}
