package com.musecafe.inventory.model;

import com.musecafe.common.ValidationException;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/** Immutable recipe line (UML D3, value object). References the inventory item by ID. */
public final class RecipeIngredient {

    private final UUID inventoryItemId;
    private final BigDecimal quantityPerServing;

    RecipeIngredient(UUID inventoryItemId, BigDecimal quantityPerServing) {
        this.inventoryItemId = Objects.requireNonNull(inventoryItemId, "inventoryItemId");
        if (quantityPerServing == null || quantityPerServing.signum() <= 0) {
            throw new ValidationException("Quantity per serving must be greater than zero");
        }
        this.quantityPerServing = quantityPerServing;
    }

    public BigDecimal getRequiredQuantity(int servings) {
        if (servings <= 0) {
            throw new ValidationException("Servings must be greater than zero");
        }
        return quantityPerServing.multiply(BigDecimal.valueOf(servings));
    }

    public UUID getInventoryItemId() {
        return inventoryItemId;
    }

    public BigDecimal getQuantityPerServing() {
        return quantityPerServing;
    }
}
