package com.musecafe.inventory.repository;

import com.musecafe.inventory.model.Supplier;
import com.musecafe.middleware.data.Repository;
import java.util.UUID;

/**
 * Persistence contract for suppliers (UML D3). Implementation: IC1. Base operations only.
 * <p><b>PLACEHOLDER (IC1, PH-08):</b> interface only; no implementation is shipped in the structural phase.
 */
public interface SupplierRepository extends Repository<Supplier, UUID> {
}
