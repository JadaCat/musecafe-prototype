package com.musecafe.cart.service;

import com.musecafe.common.Money;
import java.util.List;
import java.util.UUID;

/**
 * A cart as the customer sees it, at current menu prices (Milestone 2 P3).
 *
 * @param cartId            the open cart, or null if the customer has none yet (an empty cart)
 * @param items             lines in the order they were first added
 * @param itemCount         units across all lines
 * @param subtotal          sum of the line totals of the lines that can be ordered now
 * @param allItemsOrderable true if every line can be ordered now (always true for an empty cart)
 */
public record CartView(UUID cartId, List<Line> items, int itemCount, Money subtotal, boolean allItemsOrderable) {

    /**
     * One line. {@code orderable} is false for an item that became unavailable or was retired after it was added; such
     * a line is still shown, at its current menu price, but is not counted in the subtotal.
     */
    public record Line(UUID menuItemId, String name, String categoryName, Money unitPrice, int quantity,
                       Money lineTotal, boolean orderable) {
    }

    public static CartView empty() {
        return new CartView(null, List.of(), 0, Money.zero(), true);
    }
}
