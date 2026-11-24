package com.musecafe.order.service;

import java.util.List;

/** Checkout found cart items that can no longer be ordered; nothing was changed and the cart stays open (409). */
@SuppressWarnings("serial")
public class ItemsUnavailableException extends IllegalStateException {

    private final List<String> itemNames;

    public ItemsUnavailableException(List<String> itemNames) {
        super("These items are no longer available; remove them from the cart: " + String.join(", ", itemNames));
        this.itemNames = List.copyOf(itemNames);
    }

    public List<String> getItemNames() {
        return itemNames;
    }
}
