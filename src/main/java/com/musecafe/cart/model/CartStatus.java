package com.musecafe.cart.model;

/**
 * Cart lifecycle (Milestone 2). A customer has at most one OPEN cart. CHECKED_OUT is reserved for checkout (P5),
 * which turns the cart into an order; a checked-out cart can no longer change.
 */
public enum CartStatus {
    OPEN,
    CHECKED_OUT
}
