package com.musecafe.middleware.payment;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/** Immutable authorization request to the processor (UML D1, value object). requestId = Payment ID. */
public final class ProcessorRequest {

    private final UUID requestId;
    private final BigDecimal amount;
    private final String cardToken;
    private final String description;

    public ProcessorRequest(UUID requestId, BigDecimal amount, String cardToken, String description) {
        this.requestId = Objects.requireNonNull(requestId, "requestId");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.cardToken = cardToken;
        this.description = description;
    }

    public UUID getRequestId() {
        return requestId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCardToken() {
        return cardToken;
    }

    public String getDescription() {
        return description;
    }
}
