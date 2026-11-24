package com.musecafe.cart.model;

import com.musecafe.common.ValidationException;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * One line of a cart: a menu item and its quantity (value object, Milestone 2). The line holds no price: a cart is
 * always shown at the current menu price; prices are copied only when an order is placed (P5).
 */
public final class CartItem {

    public static final int MIN_QUANTITY = 1;
    public static final int MAX_QUANTITY = 99;

    private final UUID menuItemId;
    private final int quantity;
    private final LocalDateTime addedAt;

    /** @throws ValidationException if the quantity is not 1–99 */
    public CartItem(UUID menuItemId, int quantity, LocalDateTime addedAt) {
        this.menuItemId = Objects.requireNonNull(menuItemId, "menuItemId");
        this.quantity = requireQuantity(quantity);
        this.addedAt = Objects.requireNonNull(addedAt, "addedAt");
    }

    /** @return a copy with the new quantity; the line keeps its original position ({@code addedAt}) */
    CartItem withQuantity(int newQuantity) {
        return new CartItem(menuItemId, newQuantity, addedAt);
    }

    static int requireQuantity(int quantity) {
        if (quantity < MIN_QUANTITY || quantity > MAX_QUANTITY) {
            throw new ValidationException("Quantity must be between " + MIN_QUANTITY + " and " + MAX_QUANTITY
                    + ": " + quantity);
        }
        return quantity;
    }

    public UUID getMenuItemId() {
        return menuItemId;
    }

    public int getQuantity() {
        return quantity;
    }

    public LocalDateTime getAddedAt() {
        return addedAt;
    }
}
