package com.musecafe.payment.model;

import com.musecafe.common.BaseEntity;
import com.musecafe.common.Money;
import com.musecafe.common.ValidationException;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * A refund against a historically successful payment (UML D4). Created only through
 * {@link Payment#requestRefund}. The refund ID is the processor idempotency key, so a retried card refund reuses it.
 * <p>
 * The UML has no field for a rejection reason: {@link #reject} validates it, and the service records it in the audit log.
 */
public class Refund extends BaseEntity {

    private Money amount;
    private String reason;
    private RefundStatus status;
    private UUID requestedByAccountId;
    private UUID processedByAccountId;
    private LocalDateTime processedAt;
    private String processorReference;

    Refund(Money amount, String reason, UUID requestedByAccountId) {
        Objects.requireNonNull(amount, "amount");
        if (amount.isZero()) {
            throw new ValidationException("Refund amount must be greater than zero");
        }
        if (reason == null || reason.isBlank()) {
            throw new ValidationException("A refund reason is required");
        }
        this.amount = amount;
        this.reason = reason.trim();
        this.requestedByAccountId = Objects.requireNonNull(requestedByAccountId, "requestedByAccountId");
        this.status = RefundStatus.REQUESTED;
    }

    /**
     * Persistence reconstruction only (IC1): rebuilds a stored refund with its identity, status and both timestamps.
     *
     * @throws ValidationException if the amount is not positive, the reason is blank, or a processed or rejected
     *                             refund has no processing details
     */
    public Refund(UUID id, Money amount, String reason, RefundStatus status, UUID requestedByAccountId,
                  UUID processedByAccountId, LocalDateTime processedAt, String processorReference,
                  LocalDateTime createdAt, LocalDateTime updatedAt) {
        super(id, createdAt, updatedAt);
        Objects.requireNonNull(amount, "amount");
        if (amount.isZero()) {
            throw new ValidationException("Refund amount must be greater than zero");
        }
        if (reason == null || reason.isBlank()) {
            throw new ValidationException("A refund reason is required");
        }
        this.status = Objects.requireNonNull(status, "status");
        if (status != RefundStatus.REQUESTED && (processedByAccountId == null || processedAt == null)) {
            throw new ValidationException("Stored refund " + id + " is " + status + " without processing details");
        }
        this.amount = amount;
        this.reason = reason;
        this.requestedByAccountId = Objects.requireNonNull(requestedByAccountId, "requestedByAccountId");
        this.processedByAccountId = processedByAccountId;
        this.processedAt = processedAt;
        this.processorReference = processorReference;
    }

    /** REQUESTED → PROCESSED. The caller (Payment) treats a repeat on PROCESSED as a no-op. */
    void markProcessed(UUID processedByAccountId, String processorReference) {
        if (status != RefundStatus.REQUESTED) {
            throw new IllegalStateException("Refund is not awaiting processing: " + status);
        }
        this.processedByAccountId = Objects.requireNonNull(processedByAccountId, "processedByAccountId");
        this.processorReference = processorReference;
        this.processedAt = LocalDateTime.now();
        this.status = RefundStatus.PROCESSED;
        markUpdated();
    }

    /** REQUESTED → REJECTED. The reason is validated here and kept in the audit log. */
    void reject(UUID processedByAccountId, String reason) {
        if (status != RefundStatus.REQUESTED) {
            throw new IllegalStateException("Refund is not awaiting processing: " + status);
        }
        if (reason == null || reason.isBlank()) {
            throw new ValidationException("A rejection reason is required");
        }
        this.processedByAccountId = Objects.requireNonNull(processedByAccountId, "processedByAccountId");
        this.processedAt = LocalDateTime.now();
        this.status = RefundStatus.REJECTED;
        markUpdated();
    }

    public boolean isPending() {
        return status == RefundStatus.REQUESTED;
    }

    public Money getAmount() {
        return amount;
    }

    public String getReason() {
        return reason;
    }

    public RefundStatus getStatus() {
        return status;
    }

    public UUID getRequestedByAccountId() {
        return requestedByAccountId;
    }

    public UUID getProcessedByAccountId() {
        return processedByAccountId;
    }

    public LocalDateTime getProcessedAt() {
        return processedAt;
    }

    public String getProcessorReference() {
        return processorReference;
    }
}
