package com.musecafe.middleware.transaction;

import java.time.LocalDateTime;
import java.util.UUID;

/** Logical transaction with participation depth and rollback-only flag (UML D1). */
public class Transaction {

    private UUID transactionId;
    private TransactionStatus status;
    private LocalDateTime startedAt;
    private int depth;
    private boolean rollbackOnly;

    /** Creates an ACTIVE transaction with depth 0; the manager increments the depth on begin(). */
    public Transaction() {
        this.transactionId = UUID.randomUUID();
        this.status = TransactionStatus.ACTIVE;
        this.startedAt = LocalDateTime.now();
        this.depth = 0;
        this.rollbackOnly = false;
    }

    public boolean isActive() {
        return status == TransactionStatus.ACTIVE;
    }

    public boolean isRollbackOnly() {
        return rollbackOnly;
    }

    int incrementDepth() {
        requireActive();
        return ++depth;
    }

    /** @throws IllegalStateException if the depth would fall below zero */
    int decrementDepth() {
        requireActive();
        if (depth == 0) {
            throw new IllegalStateException("Transaction depth cannot fall below zero");
        }
        return --depth;
    }

    void markRollbackOnly() {
        requireActive();
        rollbackOnly = true;
    }

    void markCommitted() {
        requireActive();
        status = TransactionStatus.COMMITTED;
    }

    void markRolledBack() {
        requireActive();
        status = TransactionStatus.ROLLED_BACK;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public TransactionStatus getStatus() {
        return status;
    }

    public LocalDateTime getStartedAt() {
        return startedAt;
    }

    private void requireActive() {
        if (!isActive()) {
            throw new IllegalStateException("Transaction " + transactionId + " is already " + status);
        }
    }
}
