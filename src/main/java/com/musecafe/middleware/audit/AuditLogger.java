package com.musecafe.middleware.audit;

import java.util.List;
import java.util.UUID;

/** Records security- and money-related actions (UML D1). Business-neutral: targets are identified by type name and UUID. */
public interface AuditLogger {

    void record(AuditEntry entry);

    List<AuditEntry> findByTarget(String targetType, UUID targetId);
}
