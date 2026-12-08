package com.musecafe.payment.model;

import com.musecafe.common.Money;
import com.musecafe.common.PayableType;
import com.musecafe.common.ValidationException;
import java.util.UUID;

/**
 * Card payment authorized by the external processor (UML D4). Created PENDING before the processor call; the
 * processor response (or a manager's manual resolution) moves it to COMPLETED or FAILED.
 */
public class CardPayment extends Payment {

    private String processorReference;
    private String processorMessage;

    public CardPayment(UUID payableId, PayableType payableType, Money amount, String description) {
        super(payableId, payableType, amount, description);
    }

    /** Persistence reconstruction only (IC1): a stored card payment with its processor reference and message. */
    public CardPayment(StoredState stored, String processorReference, String processorMessage) {
        super(stored);
        this.processorReference = processorReference;
        this.processorMessage = processorMessage;
    }

    /**
     * Applies an authorization outcome to a PENDING payment. An approval needs the processor reference (required later
     * for refunds). Throws {@link IllegalStateException} if the payment is no longer pending.
     */
    public void applyProcessorResponse(boolean approved, String processorReference, String message) {
        if (!isOpen()) {
            throw new IllegalStateException("Payment is not pending: " + getStatus());
        }
        if (approved && (processorReference == null || processorReference.isBlank())) {
            throw new ValidationException("An approved card payment needs a processor reference");
        }
        this.processorReference = processorReference;
        this.processorMessage = message;
        if (approved) {
            markCompleted();
        } else {
            markFailed(message == null ? "Declined" : message);
        }
    }

    @Override
    public boolean requiresExternalAuthorization() {
        return true;
    }

    @Override
    public PaymentMethodType getMethodType() {
        return PaymentMethodType.CARD;
    }

    public String getProcessorReference() {
        return processorReference;
    }

    public String getProcessorMessage() {
        return processorMessage;
    }
}
