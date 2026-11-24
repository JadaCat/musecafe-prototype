package com.musecafe.payment.model;

import com.musecafe.common.Money;
import java.time.LocalDateTime;
import java.util.Objects;

/** Immutable receipt for a successful payment (UML D4, value object). Issued once per payment. */
public final class Receipt {

    private final String receiptNumber;
    private final Money amount;
    private final PaymentMethodType methodType;
    private final LocalDateTime issuedAt;

    Receipt(String receiptNumber, Money amount, PaymentMethodType methodType) {
        this.receiptNumber = Objects.requireNonNull(receiptNumber, "receiptNumber");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.methodType = Objects.requireNonNull(methodType, "methodType");
        this.issuedAt = LocalDateTime.now();
    }

    /** Persistence reconstruction only (IC1): a stored receipt with its original issue time. */
    public Receipt(String receiptNumber, Money amount, PaymentMethodType methodType, LocalDateTime issuedAt) {
        this.receiptNumber = Objects.requireNonNull(receiptNumber, "receiptNumber");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.methodType = Objects.requireNonNull(methodType, "methodType");
        this.issuedAt = Objects.requireNonNull(issuedAt, "issuedAt");
    }

    public String getReceiptNumber() {
        return receiptNumber;
    }

    public Money getAmount() {
        return amount;
    }

    public PaymentMethodType getMethodType() {
        return methodType;
    }

    public LocalDateTime getIssuedAt() {
        return issuedAt;
    }
}
