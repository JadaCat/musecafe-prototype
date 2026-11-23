package com.musecafe.middleware.audit;

import com.musecafe.middleware.data.DatabaseConnection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Audit logger (UML D1).
 * <p>
 * PLACEHOLDER (IC1): audit entries are not yet persisted. {@link #record} writes each entry to the
 * JDK log so that it is visible during development; {@link #findByTarget} cannot be served without
 * persistence and throws {@link UnsupportedOperationException}.
 */
public class DefaultAuditLogger implements AuditLogger {

    private DatabaseConnection databaseConnection;

    public DefaultAuditLogger(DatabaseConnection databaseConnection) {
        this.databaseConnection = Objects.requireNonNull(databaseConnection, "databaseConnection");
    }

    /** PLACEHOLDER (IC1): logs the entry; does not persist it. */
    @Override
    public void record(AuditEntry entry) {
        Objects.requireNonNull(entry, "entry");
        Logger.getLogger(DefaultAuditLogger.class.getName()).info(
                "AUDIT (not persisted) " + entry.getAction()
                        + " actor=" + entry.getActorAccountId()
                        + " target=" + entry.getTargetType() + ":" + entry.getTargetId()
                        + " details=" + entry.getDetails());
    }

    /** PLACEHOLDER (IC1): requires persisted audit storage. */
    @Override
    public List<AuditEntry> findByTarget(String targetType, UUID targetId) {
        throw new UnsupportedOperationException(
                "PLACEHOLDER (IC1): audit history requires persistence, which is outside the structural phase");
    }
}
