package com.musecafe.payment.model;

import com.musecafe.common.Money;
import com.musecafe.common.PayableType;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Payment taken at the counter and confirmed by staff (UML D4). The staff role check is the caller's responsibility
 * (payment has no account dependency in D0).
 */
public class CounterPayment extends Payment {

    private UUID confirmedByAccountId;
    private LocalDateTime confirmedAt;

    public CounterPayment(UUID payableId, PayableType payableType, Money amount, String description) {
        super(payableId, payableType, amount, description);
    }

    /** Persistence reconstruction only (IC1): a stored counter payment with its confirmation details. */
    public CounterPayment(StoredState stored, UUID confirmedByAccountId, LocalDateTime confirmedAt) {
        super(stored);
        this.confirmedByAccountId = confirmedByAccountId;
        this.confirmedAt = confirmedAt;
    }

    /** PENDING → COMPLETED. Throws {@link IllegalStateException} if the payment is no longer pending. */
    public void confirm(UUID confirmedByAccountId) {
        Objects.requireNonNull(confirmedByAccountId, "confirmedByAccountId");
        markCompleted();
        this.confirmedByAccountId = confirmedByAccountId;
        this.confirmedAt = getCompletedAt();
    }

    @Override
    public boolean requiresExternalAuthorization() {
        return false;
    }

    @Override
    public PaymentMethodType getMethodType() {
        return PaymentMethodType.COUNTER;
    }

    public UUID getConfirmedByAccountId() {
        return confirmedByAccountId;
    }

    public LocalDateTime getConfirmedAt() {
        return confirmedAt;
    }
}
