package com.musecafe.middleware.data;

/**
 * A database operation failed for a technical reason (connection, SQL, commit or rollback failure, lock conflict).
 * Business-rule violations are reported with {@code ValidationException} instead. Unchecked, like the domain
 * exceptions, so service code keeps its existing signatures (IC1).
 */
@SuppressWarnings("serial")
public class PersistenceException extends RuntimeException {

    private final boolean concurrencyConflict;

    public PersistenceException(String message, Throwable cause) {
        this(message, cause, false);
    }

    public PersistenceException(String message, Throwable cause, boolean concurrencyConflict) {
        super(message, cause);
        this.concurrencyConflict = concurrencyConflict;
    }

    /** @return true if the failure was a deadlock or lock timeout; the whole operation may be retried */
    public boolean isConcurrencyConflict() {
        return concurrencyConflict;
    }
}
