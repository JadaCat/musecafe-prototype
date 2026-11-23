package com.musecafe.inventory.repository;

import com.musecafe.inventory.model.InventoryItem;
import com.musecafe.middleware.data.Repository;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Persistence contract for inventory items (UML D3). Implementation: IC1.
 * <p>
 * {@code save} contract (P1–P3, S1–S3, D3-C1): insert the item's not-yet-persisted movements with
 * insert-if-absent on the primary key and on the partial unique index (item, referenceId) for CONSUMPTION;
 * on a conflict compare the stored quantity (equal: no delta; different: exception). Apply the delta only from
 * rows actually inserted (CONSUMPTION/WASTE as a conditional decrement {@code quantity_on_hand >= delta},
 * RECEIPT as an increment, ADJUSTMENT signed) in the same transaction, and return an instance carrying the
 * database quantity. Database: CHECK quantity_on_hand &gt;= 0.
 * <p><b>PLACEHOLDER (IC1, PH-08, PH-10):</b> interface only; no implementation is shipped in the structural phase.
 */
public interface InventoryItemRepository extends Repository<InventoryItem, UUID> {

    List<InventoryItem> findBelowReorderLevel();

    /** Inside an active transaction, locks the rows FOR UPDATE in ascending ID order (S4/S5). */
    List<InventoryItem> findAllByIds(Collection<UUID> ids);
}
