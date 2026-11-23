package com.musecafe.menu.service;

import com.musecafe.common.Money;
import java.util.Objects;
import java.util.UUID;

/** Immutable menu item view used by other modules, e.g. for order price snapshots (UML D3, DTO). */
public final class MenuItemSummary {

    private final UUID menuItemId;
    private final String name;
    private final Money price;
    private final String categoryName;
    private final boolean orderable;

    public MenuItemSummary(UUID menuItemId, String name, Money price, String categoryName, boolean orderable) {
        this.menuItemId = Objects.requireNonNull(menuItemId, "menuItemId");
        this.name = name;
        this.price = price;
        this.categoryName = categoryName;
        this.orderable = orderable;
    }

    public UUID getMenuItemId() {
        return menuItemId;
    }

    public String getName() {
        return name;
    }

    public Money getPrice() {
        return price;
    }

    public String getCategoryName() {
        return categoryName;
    }

    public boolean isOrderable() {
        return orderable;
    }
}
