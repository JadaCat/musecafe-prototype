package com.musecafe.middleware.transaction;

/** Lifecycle state of a {@link Transaction} (UML D1). */
public enum TransactionStatus {
    ACTIVE,
    COMMITTED,
    ROLLED_BACK
}
