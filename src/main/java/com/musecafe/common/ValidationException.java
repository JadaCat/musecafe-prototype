package com.musecafe.common;

/** A request or state change violates a business rule (UML D1). */
@SuppressWarnings("serial")
public class ValidationException extends DomainException {

    public ValidationException(String message) {
        super(message);
    }
}
