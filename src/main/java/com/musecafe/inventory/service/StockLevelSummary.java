package com.musecafe.inventory.service;

import com.musecafe.inventory.model.UnitOfMeasure;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/** Immutable current stock view (UML D3, DTO). */
public final class StockLevelSummary {

    private final UUID itemId;
    private final String name;
    private final UnitOfMeasure unit;
    private final BigDecimal quantityOnHand;
    private final BigDecimal reorderLevel;
    private final boolean belowReorderLevel;

    public StockLevelSummary(UUID itemId, String name, UnitOfMeasure unit, BigDecimal quantityOnHand,
                             BigDecimal reorderLevel, boolean belowReorderLevel) {
        this.itemId = Objects.requireNonNull(itemId, "itemId");
        this.name = name;
        this.unit = unit;
        this.quantityOnHand = quantityOnHand;
        this.reorderLevel = reorderLevel;
        this.belowReorderLevel = belowReorderLevel;
    }

    public UUID getItemId() {
        return itemId;
    }

    public String getName() {
        return name;
    }

    public UnitOfMeasure getUnit() {
        return unit;
    }

    public BigDecimal getQuantityOnHand() {
        return quantityOnHand;
    }

    public BigDecimal getReorderLevel() {
        return reorderLevel;
    }

    public boolean isBelowReorderLevel() {
        return belowReorderLevel;
    }
}
