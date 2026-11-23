package com.musecafe.menu.repository;

import com.musecafe.menu.model.MenuItem;
import com.musecafe.middleware.data.Repository;
import java.util.List;
import java.util.UUID;

/**
 * Persistence contract for menu items (UML D3). Implementation: IC1.
 * <p><b>PLACEHOLDER (IC1, PH-08):</b> interface only; no implementation is shipped in the structural phase.
 */
public interface MenuItemRepository extends Repository<MenuItem, UUID> {

    /** @return active and available items */
    List<MenuItem> findOrderable();
}
