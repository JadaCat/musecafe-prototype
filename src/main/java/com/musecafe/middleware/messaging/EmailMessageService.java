package com.musecafe.middleware.messaging;

import java.util.Objects;
import java.util.logging.Logger;

/**
 * Email delivery (UML D1).
 * <p>
 * PLACEHOLDER: no mail transport is configured in the structural phase. The message is written to the
 * JDK log and {@code false} is returned, meaning "not delivered". Callers treat notifications as
 * best effort, so this does not affect business state.
 */
public class EmailMessageService implements MessageService {

    public EmailMessageService() {
        // No configuration required for the placeholder.
    }

    /** PLACEHOLDER: logs the message and reports it as not delivered. */
    @Override
    public boolean send(Message message) {
        Objects.requireNonNull(message, "message");
        Logger.getLogger(EmailMessageService.class.getName()).info(
                "EMAIL NOT SENT (placeholder) to=" + message.getRecipient()
                        + " type=" + message.getType() + " subject=" + message.getSubject());
        return false;
    }
}
