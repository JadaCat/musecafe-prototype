package com.musecafe.inventory.model;

import com.musecafe.common.BaseEntity;
import com.musecafe.common.ValidationException;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable, append-only stock ledger entry composed in {@link InventoryItem} (UML D3).
 * Sign convention (P2): RECEIPT, CONSUMPTION and WASTE store a positive magnitude; ADJUSTMENT stores the
 * signed difference (counted − quantity on hand). The creation timestamp is the movement time.
 */
public final class StockMovement extends BaseEntity {

    private final MovementType type;
    private final BigDecimal quantity;
    private final UUID referenceId;
    private final String note;
    private final UUID performedByAccountId;

    StockMovement(MovementType type, BigDecimal quantity, UUID referenceId, String note, UUID performedByAccountId) {
        this.type = Objects.requireNonNull(type, "type");
        Objects.requireNonNull(quantity, "quantity");
        if (type == MovementType.ADJUSTMENT ? quantity.signum() == 0 : quantity.signum() <= 0) {
            throw new ValidationException("Invalid quantity " + quantity + " for movement " + type);
        }
        this.quantity = quantity;
        this.referenceId = referenceId;
        this.note = note;
        this.performedByAccountId = performedByAccountId;
    }

    public MovementType getType() {
        return type;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public UUID getReferenceId() {
        return referenceId;
    }

    public String getNote() {
        return note;
    }

    public UUID getPerformedByAccountId() {
        return performedByAccountId;
    }
}
