package com.musecafe.inventory.model;

import com.musecafe.common.BaseEntity;
import com.musecafe.common.ValidationException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Stock-keeping item with an append-only movement ledger (UML D3).
 * <p>
 * Entity methods validate and record in memory only. Persistence applies the deltas of newly inserted
 * movements with the database safeguards S1–S6 and returns the database quantity (P1–P3); that is part of the
 * repository implementation (IC1). The initial quantity is recorded as a RECEIPT movement so that the ledger
 * always explains the quantity on hand.
 */
public class InventoryItem extends BaseEntity {

    private String name;
    private UnitOfMeasure unit;
    private BigDecimal quantityOnHand;
    private BigDecimal reorderLevel;
    private UUID preferredSupplierId;
    private boolean active;
    private List<StockMovement> movements;

    public InventoryItem(String name, UnitOfMeasure unit, BigDecimal initialQuantity, BigDecimal reorderLevel) {
        if (name == null || name.isBlank()) {
            throw new ValidationException("Inventory item name is required");
        }
        this.name = name.trim();
        this.unit = Objects.requireNonNull(unit, "unit");
        this.reorderLevel = requireNonNegative(reorderLevel, "reorderLevel");
        this.quantityOnHand = BigDecimal.ZERO;
        this.active = true;
        this.movements = new ArrayList<>();
        if (requireNonNegative(initialQuantity, "initialQuantity").signum() > 0) {
            quantityOnHand = initialQuantity;
            // Added directly (not via recordMovement) so the constructor never calls the overridable markUpdated().
            movements.add(new StockMovement(MovementType.RECEIPT, initialQuantity, null, "Initial stock", null));
        }
    }

    public void restock(BigDecimal quantity, String note, UUID performedByAccountId) {
        requirePositive(quantity);
        if (!active) {
            throw new IllegalStateException("Cannot restock a deactivated inventory item");
        }
        quantityOnHand = quantityOnHand.add(quantity);
        recordMovement(MovementType.RECEIPT, quantity, null, note, performedByAccountId);
    }

    /**
     * Records consumption for an order line (referenceId = OrderItem ID). An existing CONSUMPTION for the same
     * reference with the same quantity is an idempotent retry (no-op); a different quantity is a conflict (D3-C1).
     *
     * @throws ValidationException on a conflicting retry or if stock would become negative
     */
    public void consume(BigDecimal quantity, UUID referenceId) {
        requirePositive(quantity);
        Objects.requireNonNull(referenceId, "referenceId");
        Optional<StockMovement> existing = movements.stream()
                .filter(m -> m.getType() == MovementType.CONSUMPTION && referenceId.equals(m.getReferenceId()))
                .findFirst();
        if (existing.isPresent()) {
            if (existing.get().getQuantity().compareTo(quantity) == 0) {
                return;
            }
            throw new ValidationException("Conflicting consumption for reference " + referenceId + ": recorded "
                    + existing.get().getQuantity() + ", requested " + quantity);
        }
        if (!hasAtLeast(quantity)) {
            throw new ValidationException("Insufficient stock of " + name + ": on hand " + quantityOnHand
                    + ", required " + quantity);
        }
        quantityOnHand = quantityOnHand.subtract(quantity);
        recordMovement(MovementType.CONSUMPTION, quantity, referenceId, null, null);
    }

    /** @throws ValidationException if stock would become negative */
    public void recordWaste(BigDecimal quantity, String reason, UUID performedByAccountId) {
        requirePositive(quantity);
        if (!hasAtLeast(quantity)) {
            throw new ValidationException("Waste exceeds stock on hand of " + name);
        }
        quantityOnHand = quantityOnHand.subtract(quantity);
        recordMovement(MovementType.WASTE, quantity, null, reason, performedByAccountId);
    }

    /** Sets the counted quantity; records a signed ADJUSTMENT movement unless nothing changes. */
    public void adjustTo(BigDecimal countedQuantity, String reason, UUID performedByAccountId) {
        requireNonNegative(countedQuantity, "countedQuantity");
        BigDecimal difference = countedQuantity.subtract(quantityOnHand);
        if (difference.signum() == 0) {
            return;
        }
        quantityOnHand = countedQuantity;
        recordMovement(MovementType.ADJUSTMENT, difference, null, reason, performedByAccountId);
    }

    public boolean hasAtLeast(BigDecimal quantity) {
        return quantityOnHand.compareTo(quantity) >= 0;
    }

    public boolean hasMovementFor(MovementType type, UUID referenceId) {
        return movements.stream().anyMatch(m -> m.getType() == type && Objects.equals(referenceId, m.getReferenceId()));
    }

    /** @return true if the quantity on hand is strictly below the reorder level */
    public boolean isBelowReorderLevel() {
        return quantityOnHand.compareTo(reorderLevel) < 0;
    }

    public void changeReorderLevel(BigDecimal reorderLevel) {
        this.reorderLevel = requireNonNegative(reorderLevel, "reorderLevel");
        markUpdated();
    }

    public void assignSupplier(UUID supplierId) {
        this.preferredSupplierId = Objects.requireNonNull(supplierId, "supplierId");
        markUpdated();
    }

    public void deactivate() {
        if (active) {
            active = false;
            markUpdated();
        }
    }

    private void recordMovement(MovementType type, BigDecimal quantity, UUID referenceId, String note, UUID performedByAccountId) {
        movements.add(new StockMovement(type, quantity, referenceId, note, performedByAccountId));
        markUpdated();
    }

    public List<StockMovement> getMovements() {
        return Collections.unmodifiableList(movements);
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

    public UUID getPreferredSupplierId() {
        return preferredSupplierId;
    }

    public boolean isActive() {
        return active;
    }

    private static void requirePositive(BigDecimal quantity) {
        if (quantity == null || quantity.signum() <= 0) {
            throw new ValidationException("Quantity must be greater than zero");
        }
    }

    private static BigDecimal requireNonNegative(BigDecimal value, String field) {
        if (value == null || value.signum() < 0) {
            throw new ValidationException(field + " must be zero or greater");
        }
        return value;
    }
}
