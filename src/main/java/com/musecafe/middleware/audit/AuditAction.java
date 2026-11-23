package com.musecafe.middleware.audit;

/** Generic, business-neutral audit actions (UML D1). */
public enum AuditAction {
    LOGIN_SUCCESS,
    LOGIN_FAILURE,
    LOGOUT,
    CREATE,
    UPDATE,
    CANCEL,
    PAYMENT,
    REFUND,
    PERMISSION_CHANGE
}
