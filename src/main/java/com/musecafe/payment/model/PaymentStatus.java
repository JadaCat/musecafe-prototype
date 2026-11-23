package com.musecafe.payment.model;

/**
 * Current status of a payment attempt (UML D4). PENDING is the only open status. A payment that reached COMPLETED keeps
 * its historical success ({@code completedAt}) when it later moves to PARTIALLY_REFUNDED or REFUNDED.
 */
public enum PaymentStatus {
    PENDING,
    COMPLETED,
    FAILED,
    VOIDED,
    PARTIALLY_REFUNDED,
    REFUNDED
}
