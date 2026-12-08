package com.musecafe.order.model;

/**
 * Order lifecycle (Milestone 2 P5), always derived from the order's payments, which are the source of truth.
 * <ul>
 *   <li>{@code AWAITING_PAYMENT}: placed; no payment has succeeded and none is pending (none attempted yet, or the
 *       last one was declined). A payment may be attempted.</li>
 *   <li>{@code PAYMENT_PENDING}: a payment attempt has an unknown outcome; it is never retried automatically and must
 *       be resolved first.</li>
 *   <li>{@code PAID}: a payment succeeded (terminal; the order can never be charged again).</li>
 * </ul>
 * Staff order handling (preparing, ready, collected) is out of scope for Milestone 2.
 */
public enum OrderStatus {
    AWAITING_PAYMENT,
    PAYMENT_PENDING,
    PAID
}
