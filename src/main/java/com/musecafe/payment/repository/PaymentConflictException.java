package com.musecafe.payment.repository;

/**
 * A payment write conflicts with the stored state (PH-14): another request already moved the payment out of the state
 * this save started from, or the database rejected a second open or successful payment for the same payable.
 * <p>
 * The stored outcome is never overwritten; the caller's transaction is rolled back. It is an
 * {@link IllegalStateException}, so controllers report it as 409 Conflict; the caller may reload and retry.
 */
@SuppressWarnings("serial")
public class PaymentConflictException extends IllegalStateException {

    public PaymentConflictException(String message) {
        super(message);
    }
}
