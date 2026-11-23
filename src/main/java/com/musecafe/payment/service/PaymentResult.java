package com.musecafe.payment.service;

import com.musecafe.common.Money;
import com.musecafe.common.PayableType;
import com.musecafe.payment.model.PaymentMethodType;
import com.musecafe.payment.model.PaymentStatus;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable view of one payment attempt (UML D4, DTO).
 * {@link #isSuccessful()} is historical success ({@code completedAt != null}) and stays true after refunds;
 * {@link #getStatus()} is the current status.
 */
public final class PaymentResult {

    private final UUID paymentId;
    private final UUID payableId;
    private final PayableType payableType;
    private final PaymentMethodType methodType;
    private final PaymentStatus status;
    private final Money amount;
    private final Money refundedTotal;
    private final String statusReason;
    private final LocalDateTime attemptedAt;
    private final LocalDateTime completedAt;

    public PaymentResult(UUID paymentId, UUID payableId, PayableType payableType, PaymentMethodType methodType,
                         PaymentStatus status, Money amount, Money refundedTotal, String statusReason,
                         LocalDateTime attemptedAt, LocalDateTime completedAt) {
        this.paymentId = Objects.requireNonNull(paymentId, "paymentId");
        this.payableId = Objects.requireNonNull(payableId, "payableId");
        this.payableType = Objects.requireNonNull(payableType, "payableType");
        this.methodType = Objects.requireNonNull(methodType, "methodType");
        this.status = Objects.requireNonNull(status, "status");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.refundedTotal = refundedTotal == null ? Money.zero() : refundedTotal;
        this.statusReason = statusReason;
        this.attemptedAt = attemptedAt;
        this.completedAt = completedAt;
    }

    public boolean isSuccessful() {
        return completedAt != null;
    }

    public boolean isPending() {
        return status == PaymentStatus.PENDING;
    }

    public boolean isFullyRefunded() {
        return status == PaymentStatus.REFUNDED;
    }

    /** amount − processed refunds. */
    public Money getNetAmount() {
        return amount.subtract(refundedTotal);
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public UUID getPayableId() {
        return payableId;
    }

    public PayableType getPayableType() {
        return payableType;
    }

    public PaymentMethodType getMethodType() {
        return methodType;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public Money getAmount() {
        return amount;
    }

    public Money getRefundedTotal() {
        return refundedTotal;
    }

    public String getStatusReason() {
        return statusReason;
    }

    public LocalDateTime getAttemptedAt() {
        return attemptedAt;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }
}
