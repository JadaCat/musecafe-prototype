package com.musecafe.middleware.messaging;

import java.time.LocalDateTime;
import java.util.Objects;

/** Immutable outgoing message (UML D1, value object). */
public final class Message {

    private final String recipient;
    private final MessageType type;
    private final String subject;
    private final String body;
    private final LocalDateTime createdAt;

    public Message(String recipient, MessageType type, String subject, String body) {
        this.recipient = Objects.requireNonNull(recipient, "recipient");
        this.type = Objects.requireNonNull(type, "type");
        this.subject = subject;
        this.body = body;
        this.createdAt = LocalDateTime.now();
    }

    public String getRecipient() {
        return recipient;
    }

    public MessageType getType() {
        return type;
    }

    public String getSubject() {
        return subject;
    }

    public String getBody() {
        return body;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
