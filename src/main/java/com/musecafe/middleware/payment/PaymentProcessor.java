package com.musecafe.middleware.payment;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Boundary to the external card processor (UML D1).
 * Must never be called while a database transaction is active.
 * {@code ProcessorRequest.requestId} (the payment ID) and {@code refundId} are idempotency keys.
 */
public interface PaymentProcessor {

    ProcessorResponse authorize(ProcessorRequest request);

    ProcessorResponse refund(UUID refundId, String processorReference, BigDecimal amount);
}
