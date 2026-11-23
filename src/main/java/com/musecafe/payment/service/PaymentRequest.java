package com.musecafe.payment.service;

import com.musecafe.common.Money;
import com.musecafe.common.PayableType;
import java.util.Objects;
import java.util.UUID;

/** Immutable request to pay for a payable (UML D4, DTO). The amount is validated by the payment model (> 0). */
public final class PaymentRequest {

    private final UUID payableId;
    private final PayableType payableType;
    private final Money amount;
    private final String description;

    public PaymentRequest(UUID payableId, PayableType payableType, Money amount, String description) {
        this.payableId = Objects.requireNonNull(payableId, "payableId");
        this.payableType = Objects.requireNonNull(payableType, "payableType");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.description = description;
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
}
