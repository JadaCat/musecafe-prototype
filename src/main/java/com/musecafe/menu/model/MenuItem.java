package com.musecafe.menu.model;

import com.musecafe.common.BaseEntity;
import com.musecafe.common.Money;
import com.musecafe.common.ValidationException;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * A sellable item with its current price and availability (UML D3).
 * New items are active and available. Retired items are kept for history and can never be ordered again.
 */
public class MenuItem extends BaseEntity {

    private UUID categoryId;
    private String name;
    private String description;
    private Money price;
    private boolean available;
    private boolean active;

    public MenuItem(UUID categoryId, String name, String description, Money price) {
        this.categoryId = Objects.requireNonNull(categoryId, "categoryId");
        this.name = requireName(name);
        this.description = description;
        this.price = requirePrice(price);
        this.available = true;
        this.active = true;
    }

    /**
     * Persistence reconstruction only (IC1): rebuilds a stored item with its stored identity, price, availability,
     * active flag and both timestamps. No timestamp is changed. The same rules as for a new item apply: a name, a
     * price above zero, and a retired item is never available.
     *
     * @throws ValidationException if the stored state breaks those rules
     */
    public MenuItem(UUID id, UUID categoryId, String name, String description, Money price, boolean available,
                    boolean active, LocalDateTime createdAt, LocalDateTime updatedAt) {
        super(id, createdAt, updatedAt);
        this.categoryId = Objects.requireNonNull(categoryId, "categoryId");
        this.name = requireName(name);
        this.description = description;
        this.price = requirePrice(price);
        if (available && !active) {
            throw new ValidationException("A retired menu item cannot be available");
        }
        this.available = available;
        this.active = active;
    }

    public void changePrice(Money newPrice) {
        this.price = requirePrice(newPrice);
        markUpdated();
    }

    public void updateDetails(String name, String description) {
        this.name = requireName(name);
        this.description = description;
        markUpdated();
    }

    public void moveToCategory(UUID categoryId) {
        this.categoryId = Objects.requireNonNull(categoryId, "categoryId");
        markUpdated();
    }

    /** @throws IllegalStateException if the item has been retired */
    public void markAvailable() {
        if (!active) {
            throw new IllegalStateException("A retired menu item cannot be made available");
        }
        available = true;
        markUpdated();
    }

    public void markUnavailable() {
        available = false;
        markUpdated();
    }

    public void retire() {
        active = false;
        available = false;
        markUpdated();
    }

    public boolean isOrderable() {
        return available && active;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public Money getPrice() {
        return price;
    }

    public boolean isAvailable() {
        return available;
    }

    public boolean isActive() {
        return active;
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new ValidationException("Menu item name is required");
        }
        return name.trim();
    }

    private static Money requirePrice(Money price) {
        Objects.requireNonNull(price, "price");
        if (price.isZero()) {
            throw new ValidationException("Menu item price must be greater than zero");
        }
        return price;
    }
}
