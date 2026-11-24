package com.musecafe.cart.service;

/** The customer has no open cart, or it is empty, so there is nothing to check out (409). */
@SuppressWarnings("serial")
public class EmptyCartException extends IllegalStateException {

    public EmptyCartException(String message) {
        super(message);
    }
}
