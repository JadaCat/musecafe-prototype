package com.musecafe.payment.model;

/** Refund lifecycle (UML D4): REQUESTED → PROCESSED or REJECTED. */
public enum RefundStatus {
    REQUESTED,
    PROCESSED,
    REJECTED
}
