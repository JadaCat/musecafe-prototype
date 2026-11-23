package com.musecafe.common;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Identity and audit timestamps shared by every persistent entity (UML D1).
 * Equality is based on the entity identifier and concrete class.
 */
public abstract class BaseEntity {

    private final UUID id;
    private final LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** Creates a new entity with a random identifier and the current time. */
    protected BaseEntity() {
        this(UUID.randomUUID(), LocalDateTime.now());
    }

    /** Rebuilds an existing entity with a stored identity (used by persistence mapping, IC1). */
    protected BaseEntity(UUID id, LocalDateTime createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = createdAt;
    }

    /**
     * Rebuilds a stored entity with its exact identity and both audit timestamps (persistence mapping, IC1).
     * Unlike {@link #BaseEntity(UUID, LocalDateTime)} the stored {@code updatedAt} is kept, not reset.
     */
    protected BaseEntity(UUID id, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    /** Called by subclasses after every state change. */
    protected void markUpdated() {
        this.updatedAt = LocalDateTime.now();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (other == null || getClass() != other.getClass()) {
            return false;
        }
        return id.equals(((BaseEntity) other).id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    public UUID getId() {
        return id;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
