package com.musecafe.common;

import java.util.UUID;

/** A requested entity does not exist (UML D1). */
@SuppressWarnings("serial")
public class NotFoundException extends DomainException {

    private String entityType;
    private UUID entityId;

    public NotFoundException(String entityType, UUID entityId) {
        super(entityType + " not found: " + entityId);
        this.entityType = entityType;
        this.entityId = entityId;
    }

    public String getEntityType() {
        return entityType;
    }

    public UUID getEntityId() {
        return entityId;
    }
}
