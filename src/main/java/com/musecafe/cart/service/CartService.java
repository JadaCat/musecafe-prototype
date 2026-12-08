package com.musecafe.cart.service;

import java.util.UUID;

/**
 * The customer's shopping cart (Milestone 2 P3). Every operation is for the given customer's single OPEN cart; the
 * caller (the controller) takes the customer id from the authenticated session, never from the request.
 * Every operation returns the cart as it now is, at current menu prices.
 */
public interface CartService {

    /** The open cart, or an empty view if the customer has none (nothing is created). */
    CartView getCart(UUID customerId);

    /**
     * Adds the quantity (1–99) of an orderable menu item, merging it into an existing line (at most 99 per line).
     * Creates the cart on first use.
     *
     * @throws com.musecafe.common.NotFoundException     if the menu item does not exist
     * @throws IllegalStateException                     if the menu item is unavailable or retired
     * @throws com.musecafe.common.ValidationException   for an invalid quantity
     */
    CartView addItem(UUID customerId, UUID menuItemId, int quantity);

    /**
     * Sets a line's quantity (0–99; 0 removes the line). Raising a quantity requires the item to be orderable;
     * lowering it or removing the line is always allowed.
     *
     * @throws com.musecafe.common.NotFoundException if the item is not in the cart
     */
    CartView setItemQuantity(UUID customerId, UUID menuItemId, int quantity);

    /** @throws com.musecafe.common.NotFoundException if the item is not in the cart */
    CartView removeItem(UUID customerId, UUID menuItemId);

    /** Removes every line (the cart stays open). A customer without a cart gets an empty view. */
    CartView clear(UUID customerId);

    /**
     * Checkout (P5): locks the customer's open cart, marks it CHECKED_OUT and returns its lines. Intended to run inside
     * the caller's transaction (it joins it), so that if the order cannot be created the cart stays open unchanged.
     *
     * @throws EmptyCartException if the customer has no open cart or it is empty
     */
    CheckedOutCart checkOut(UUID customerId);
}
