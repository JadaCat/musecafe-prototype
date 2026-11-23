package com.musecafe.inventory.service;

import com.musecafe.common.MetricSummary;
import com.musecafe.inventory.model.UnitOfMeasure;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Public contract of FC-05 Inventory Management (UML D3). */
public interface InventoryService {

    UUID addInventoryItem(String name, UnitOfMeasure unit, BigDecimal initialQuantity, BigDecimal reorderLevel);

    void restock(UUID itemId, BigDecimal quantity, String note, UUID performedByAccountId);

    void recordWaste(UUID itemId, BigDecimal quantity, String reason, UUID performedByAccountId);

    void adjustStock(UUID itemId, BigDecimal countedQuantity, String reason, UUID performedByAccountId);

    /** Create-or-update: replaces the ingredients of an existing recipe (D3 F5). @return recipe ID */
    UUID defineRecipe(UUID menuItemId, Map<UUID, BigDecimal> ingredientQuantities);

    /** Advisory check without locks; a menu item without a recipe always has sufficient stock. */
    boolean hasSufficientStock(UUID menuItemId, int servings);

    /**
     * Deducts the recipe quantities for one order line. Joins the caller's transaction (owned by
     * OrderServiceImpl.completeOrder): any failure marks it rollback-only so all lines roll back together.
     * If no recipe exists for the menu item, returns normally without creating stock movements (D3 F1).
     * Idempotent per (inventory item, orderItemId); a conflicting retry is rejected (D3-C1). Never sends messages (N1).
     */
    void deductForMenuItem(UUID menuItemId, int servings, UUID orderItemId);

    List<StockLevelSummary> getLowStockItems();

    UUID registerSupplier(String name, String contactEmail, String phoneNumber);

    void assignItemToSupplier(UUID supplierId, UUID itemId);

    /** Historical movement totals per item for [from 00:00, (to + 1) 00:00) local time. */
    MetricSummary getStockSummary(LocalDate from, LocalDate to);
}
