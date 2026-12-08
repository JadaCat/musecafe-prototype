package com.musecafe.middleware.payment;

/**
 * The payment processor gave no answer (for example a timeout), so the outcome of the request is unknown.
 * The caller must treat the payment as unresolved, not as declined.
 */
@SuppressWarnings("serial")
public class ProcessorUnavailableException extends RuntimeException {

    public ProcessorUnavailableException(String message) {
        super(message);
    }
}
