package com.musecafe.cart.repository;

/**
 * The customer already has an OPEN cart (it was created concurrently). The caller's transaction is rolled back; the
 * caller reloads the existing cart and applies its change to it. Reported as 409 if it ever reaches a controller.
 */
@SuppressWarnings("serial")
public class CartConflictException extends IllegalStateException {

    public CartConflictException(String message) {
        super(message);
    }
}
