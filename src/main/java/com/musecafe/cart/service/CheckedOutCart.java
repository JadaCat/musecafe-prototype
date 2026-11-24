package com.musecafe.cart.service;

import com.musecafe.cart.model.CartItem;
import java.util.List;
import java.util.UUID;

/**
 * The lines of a cart that was just checked out (P5), in the order they were first added. Quantities only: the order
 * takes names and prices from the menu at the moment it is placed.
 */
public record CheckedOutCart(UUID cartId, List<CartItem> items) {

    public CheckedOutCart {
        items = List.copyOf(items);
    }
}
