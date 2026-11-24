package com.musecafe.order.model;

import com.musecafe.common.Money;
import com.musecafe.common.ValidationException;
import java.util.Objects;
import java.util.UUID;

/**
 * One line of an order (value object, Milestone 2 P5): a copy of the menu item's name and price at the moment the
 * order was placed, so later menu changes never alter a placed order.
 */
public final class OrderItem {

    private final int lineNumber;
    private final UUID menuItemId;
    private final String name;
    private final Money unitPrice;
    private final int quantity;
    private final Money lineTotal;

    /**
     * @throws ValidationException if the line number is below 1, the name is blank, the price is zero, the quantity is
     *                             not 1–99, or the total is not price × quantity
     */
    public OrderItem(int lineNumber, UUID menuItemId, String name, Money unitPrice, int quantity, Money lineTotal) {
        if (lineNumber < 1) {
            throw new ValidationException("Line numbers start at 1");
        }
        if (name == null || name.isBlank()) {
            throw new ValidationException("An order line needs the item name");
        }
        Objects.requireNonNull(unitPrice, "unitPrice");
        if (unitPrice.isZero()) {
            throw new ValidationException("An order line needs a price above zero");
        }
        if (quantity < 1 || quantity > 99) {
            throw new ValidationException("Quantity must be between 1 and 99: " + quantity);
        }
        if (!unitPrice.multiply(quantity).equals(Objects.requireNonNull(lineTotal, "lineTotal"))) {
            throw new ValidationException("Line total " + lineTotal + " is not " + unitPrice + " x " + quantity);
        }
        this.lineNumber = lineNumber;
        this.menuItemId = Objects.requireNonNull(menuItemId, "menuItemId");
        this.name = name;
        this.unitPrice = unitPrice;
        this.quantity = quantity;
        this.lineTotal = lineTotal;
    }

    /** A line priced from the menu: the total is computed. */
    public static OrderItem of(int lineNumber, UUID menuItemId, String name, Money unitPrice, int quantity) {
        return new OrderItem(lineNumber, menuItemId, name, unitPrice, quantity, unitPrice.multiply(quantity));
    }

    public int getLineNumber() {
        return lineNumber;
    }

    public UUID getMenuItemId() {
        return menuItemId;
    }

    public String getName() {
        return name;
    }

    public Money getUnitPrice() {
        return unitPrice;
    }

    public int getQuantity() {
        return quantity;
    }

    public Money getLineTotal() {
        return lineTotal;
    }
}
