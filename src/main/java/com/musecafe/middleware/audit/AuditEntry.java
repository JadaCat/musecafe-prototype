package com.musecafe.middleware.audit;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/** Immutable audit record (UML D1, value object). actorAccountId and targetId may be null (e.g. failed login). */
public final class AuditEntry {

    private final UUID entryId;
    private final UUID actorAccountId;
    private final AuditAction action;
    private final String targetType;
    private final UUID targetId;
    private final String details;
    private final LocalDateTime occurredAt;

    public AuditEntry(UUID actorAccountId, AuditAction action, String targetType, UUID targetId, String details) {
        this.entryId = UUID.randomUUID();
        this.actorAccountId = actorAccountId;
        this.action = Objects.requireNonNull(action, "action");
        this.targetType = Objects.requireNonNull(targetType, "targetType");
        this.targetId = targetId;
        this.details = details;
        this.occurredAt = LocalDateTime.now();
    }

    public UUID getEntryId() {
        return entryId;
    }

    public UUID getActorAccountId() {
        return actorAccountId;
    }

    public AuditAction getAction() {
        return action;
    }

    public String getTargetType() {
        return targetType;
    }

    public UUID getTargetId() {
        return targetId;
    }

    public String getDetails() {
        return details;
    }

    public LocalDateTime getOccurredAt() {
        return occurredAt;
    }
}
