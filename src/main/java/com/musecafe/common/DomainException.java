package com.musecafe.common;

/** Base type for business-rule violations (UML D1). */
@SuppressWarnings("serial")
public abstract class DomainException extends RuntimeException {

    protected DomainException(String message) {
        super(message);
    }
}
