package com.musecafe.payment.model;

import com.musecafe.common.BaseEntity;
import com.musecafe.common.Money;
import com.musecafe.common.NotFoundException;
import com.musecafe.common.PayableType;
import com.musecafe.common.ValidationException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * One payment attempt for a payable (order, reservation or event registration) (UML D4).
 * <ul>
 *   <li><b>Historical success vs current status:</b> {@link #wasSuccessful()} is {@code completedAt != null} and stays
 *       true after refunds; {@link #isCompleted()} is {@code status == COMPLETED}; {@link #isFullyRefunded()} is
 *       {@code status == REFUNDED}.</li>
 *   <li>Lifecycle: PENDING → COMPLETED | FAILED | VOIDED; COMPLETED → PARTIALLY_REFUNDED → REFUNDED.
 *       FAILED and VOIDED are terminal.</li>
 *   <li>Refunds only after historical success; Σ(PROCESSED + REQUESTED) ≤ amount.</li>
 * </ul>
 */
public abstract class Payment extends BaseEntity {

    private UUID payableId;
    private PayableType payableType;
    private Money amount;
    private String description;
    private PaymentStatus status;
    private String statusReason;
    private LocalDateTime completedAt;
    private List<Refund> refunds;
    private Receipt receipt;

    protected Payment(UUID payableId, PayableType payableType, Money amount, String description) {
        this.payableId = Objects.requireNonNull(payableId, "payableId");
        this.payableType = Objects.requireNonNull(payableType, "payableType");
        Objects.requireNonNull(amount, "amount");
        if (amount.isZero()) {
            throw new ValidationException("Payment amount must be greater than zero");
        }
        this.amount = amount;
        this.description = description;
        this.status = PaymentStatus.PENDING;
        this.refunds = new ArrayList<>();
    }

    public abstract boolean requiresExternalAuthorization();

    public abstract PaymentMethodType getMethodType();

    /** PENDING → COMPLETED; sets {@code completedAt} (historical success). */
    protected void markCompleted() {
        requireOpen();
        this.status = PaymentStatus.COMPLETED;
        this.statusReason = null;
        this.completedAt = LocalDateTime.now();
        markUpdated();
    }

    /** PENDING → FAILED (terminal). */
    protected void markFailed(String reason) {
        requireOpen();
        this.status = PaymentStatus.FAILED;
        this.statusReason = reason;
        markUpdated();
    }

    /** PENDING → VOIDED (terminal). A repeat on VOIDED is a no-op; any other status is rejected. */
    public void cancelPending(String reason) {
        if (status == PaymentStatus.VOIDED) {
            return;
        }
        requireOpen();
        this.status = PaymentStatus.VOIDED;
        this.statusReason = reason;
        markUpdated();
    }

    public boolean isOpen() {
        return status == PaymentStatus.PENDING;
    }

    public boolean wasSuccessful() {
        return completedAt != null;
    }

    public boolean isCompleted() {
        return status == PaymentStatus.COMPLETED;
    }

    public boolean isFullyRefunded() {
        return status == PaymentStatus.REFUNDED;
    }

    public boolean belongsTo(UUID payableId, PayableType payableType) {
        return this.payableId.equals(payableId) && this.payableType == payableType;
    }

    /**
     * Records a REQUESTED refund. Allowed only after historical success and only up to the refundable balance, which
     * already subtracts other REQUESTED refunds, so two pending requests cannot together exceed the amount.
     */
    public Refund requestRefund(Money amount, String reason, UUID requestedByAccountId) {
        if (!wasSuccessful()) {
            throw new IllegalStateException("Only a successful payment can be refunded");
        }
        Objects.requireNonNull(amount, "amount");
        if (amount.isGreaterThan(getRefundableBalance())) {
            throw new ValidationException("Refund " + amount + " exceeds the refundable balance " + getRefundableBalance());
        }
        Refund refund = new Refund(amount, reason, requestedByAccountId);
        refunds.add(refund);
        markUpdated();
        return refund;
    }

    /**
     * Marks a refund PROCESSED and updates the status to PARTIALLY_REFUNDED or REFUNDED.
     * Conditional: a repeat for a refund that is already PROCESSED is a no-op (retry after an unknown outcome).
     */
    public void recordRefundProcessed(UUID refundId, UUID processedByAccountId, String processorReference) {
        Refund refund = requireRefund(refundId);
        if (refund.getStatus() == RefundStatus.PROCESSED) {
            return;
        }
        refund.markProcessed(processedByAccountId, processorReference);
        this.status = getRefundedTotal().equals(amount) ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED;
        markUpdated();
    }

    /** REQUESTED → REJECTED; the amount returns to the refundable balance. A repeat on REJECTED is a no-op. */
    public void rejectRefund(UUID refundId, UUID processedByAccountId, String reason) {
        Refund refund = requireRefund(refundId);
        if (refund.getStatus() == RefundStatus.REJECTED) {
            return;
        }
        refund.reject(processedByAccountId, reason);
        markUpdated();
    }

    public Optional<Refund> findRefund(UUID refundId) {
        return refunds.stream().filter(r -> r.getId().equals(refundId)).findFirst();
    }

    /** Sum of PROCESSED refunds. */
    public Money getRefundedTotal() {
        return refunds.stream().filter(r -> r.getStatus() == RefundStatus.PROCESSED)
                .map(Refund::getAmount).reduce(Money.zero(), Money::add);
    }

    /** amount − PROCESSED − REQUESTED refunds. */
    public Money getRefundableBalance() {
        Money committed = refunds.stream().filter(r -> r.getStatus() != RefundStatus.REJECTED)
                .map(Refund::getAmount).reduce(Money.zero(), Money::add);
        return amount.subtract(committed);
    }

    /** Issues the receipt once; a repeat returns the existing receipt. Only after historical success. */
    public Receipt issueReceipt(String receiptNumber) {
        if (!wasSuccessful()) {
            throw new IllegalStateException("A receipt is issued only for a successful payment");
        }
        if (receipt == null) {
            receipt = new Receipt(receiptNumber, amount, getMethodType());
            markUpdated();
        }
        return receipt;
    }

    public List<Refund> getRefunds() {
        return Collections.unmodifiableList(refunds);
    }

    public Optional<Receipt> getReceipt() {
        return Optional.ofNullable(receipt);
    }

    public UUID getPayableId() {
        return payableId;
    }

    public PayableType getPayableType() {
        return payableType;
    }

    public Money getAmount() {
        return amount;
    }

    public String getDescription() {
        return description;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public String getStatusReason() {
        return statusReason;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    private void requireOpen() {
        if (!isOpen()) {
            throw new IllegalStateException("Payment is not pending: " + status);
        }
    }

    private Refund requireRefund(UUID refundId) {
        return findRefund(refundId).orElseThrow(() -> new NotFoundException("Refund", refundId));
    }
}
