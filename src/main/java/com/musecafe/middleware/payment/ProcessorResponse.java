package com.musecafe.middleware.payment;

import java.time.LocalDateTime;

/** Immutable processor outcome (UML D1, value object). */
public final class ProcessorResponse {

    private final boolean approved;
    private final String processorReference;
    private final String message;
    private final LocalDateTime processedAt;

    public ProcessorResponse(boolean approved, String processorReference, String message) {
        this.approved = approved;
        this.processorReference = processorReference;
        this.message = message;
        this.processedAt = LocalDateTime.now();
    }

    public boolean isApproved() {
        return approved;
    }

    public String getProcessorReference() {
        return processorReference;
    }

    public String getMessage() {
        return message;
    }

    public LocalDateTime getProcessedAt() {
        return processedAt;
    }
}
