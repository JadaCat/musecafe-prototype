package com.musecafe.cart.model;

import com.musecafe.common.BaseEntity;
import com.musecafe.common.NotFoundException;
import com.musecafe.common.ValidationException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A customer's shopping cart (Milestone 2): at most one line per menu item, each with a quantity of 1–99, in the
 * order the items were first added. Only an OPEN cart can change. Availability and prices are not the cart's concern:
 * the service checks orderability when items are added, and the cart is shown at current menu prices.
 */
public class Cart extends BaseEntity {

    private final UUID customerId;
    private CartStatus status;
    private final Map<UUID, CartItem> items;

    /** A new, empty, OPEN cart for the customer. */
    public Cart(UUID customerId) {
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.status = CartStatus.OPEN;
        this.items = new LinkedHashMap<>();
    }

    /**
     * Persistence reconstruction only: a stored cart with its identity, status, lines (any order) and both timestamps.
     *
     * @throws ValidationException if two lines name the same menu item
     */
    public Cart(UUID id, UUID customerId, CartStatus status, List<CartItem> items, LocalDateTime createdAt,
                LocalDateTime updatedAt) {
        super(id, createdAt, updatedAt);
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.status = Objects.requireNonNull(status, "status");
        this.items = new LinkedHashMap<>();
        List<CartItem> ordered = new ArrayList<>(Objects.requireNonNull(items, "items"));
        ordered.sort(Comparator.comparing(CartItem::getAddedAt).thenComparing(CartItem::getMenuItemId));
        for (CartItem item : ordered) {
            if (this.items.putIfAbsent(item.getMenuItemId(), item) != null) {
                throw new ValidationException("Stored cart " + id + " lists menu item " + item.getMenuItemId() + " twice");
            }
        }
    }

    /**
     * Adds the quantity to the item's line, creating the line if needed (quantities are merged).
     *
     * @throws ValidationException   if the quantity is not 1–99, or the merged quantity would exceed 99
     * @throws IllegalStateException if the cart is not open
     */
    public void addItem(UUID menuItemId, int quantity) {
        Objects.requireNonNull(menuItemId, "menuItemId");
        requireOpen();
        CartItem.requireQuantity(quantity);
        CartItem existing = items.get(menuItemId);
        if (existing == null) {
            items.put(menuItemId, new CartItem(menuItemId, quantity, LocalDateTime.now()));
        } else {
            int merged = existing.getQuantity() + quantity;
            if (merged > CartItem.MAX_QUANTITY) {
                throw new ValidationException("A cart line can hold at most " + CartItem.MAX_QUANTITY
                        + "; it already has " + existing.getQuantity());
            }
            items.put(menuItemId, existing.withQuantity(merged));
        }
        markUpdated();
    }

    /**
     * Sets the quantity of an existing line; 0 removes the line.
     *
     * @throws ValidationException   if the quantity is not 0–99
     * @throws NotFoundException     if the item is not in the cart
     * @throws IllegalStateException if the cart is not open
     */
    public void setQuantity(UUID menuItemId, int quantity) {
        requireOpen();
        CartItem existing = requireLine(menuItemId);
        if (quantity == 0) {
            items.remove(menuItemId);
        } else {
            items.put(menuItemId, existing.withQuantity(CartItem.requireQuantity(quantity)));
        }
        markUpdated();
    }

    /**
     * @throws NotFoundException     if the item is not in the cart
     * @throws IllegalStateException if the cart is not open
     */
    public void removeItem(UUID menuItemId) {
        requireOpen();
        requireLine(menuItemId);
        items.remove(menuItemId);
        markUpdated();
    }

    /** Removes every line. @throws IllegalStateException if the cart is not open */
    public void clear() {
        requireOpen();
        if (!items.isEmpty()) {
            items.clear();
            markUpdated();
        }
    }

    /**
     * OPEN → CHECKED_OUT, when an order is placed from this cart (P5). A checked-out cart never changes again; the
     * customer's next addition creates a new open cart.
     *
     * @throws IllegalStateException if the cart is not open or is empty
     */
    public void markCheckedOut() {
        requireOpen();
        if (items.isEmpty()) {
            throw new IllegalStateException("An empty cart cannot be checked out");
        }
        status = CartStatus.CHECKED_OUT;
        markUpdated();
    }

    public Optional<CartItem> findItem(UUID menuItemId) {
        return Optional.ofNullable(items.get(menuItemId));
    }

    /** Lines in the order their items were first added. */
    public List<CartItem> getItems() {
        return List.copyOf(items.values());
    }

    /** Total number of units across all lines. */
    public int getItemCount() {
        return items.values().stream().mapToInt(CartItem::getQuantity).sum();
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    public boolean isOpen() {
        return status == CartStatus.OPEN;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public CartStatus getStatus() {
        return status;
    }

    private CartItem requireLine(UUID menuItemId) {
        Objects.requireNonNull(menuItemId, "menuItemId");
        CartItem line = items.get(menuItemId);
        if (line == null) {
            throw new NotFoundException("CartItem", menuItemId);
        }
        return line;
    }

    private void requireOpen() {
        if (!isOpen()) {
            throw new IllegalStateException("Cart " + getId() + " is " + status + " and can no longer change");
        }
    }
}
