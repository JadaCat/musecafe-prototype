package com.musecafe.menu.repository;

import com.musecafe.menu.model.MenuCategory;
import com.musecafe.middleware.data.Repository;
import java.util.List;
import java.util.UUID;

/**
 * Persistence contract for menu categories (UML D3). Implementation: IC1.
 * <p><b>PLACEHOLDER (IC1, PH-08):</b> interface only; no implementation is shipped in the structural phase.
 */
public interface MenuCategoryRepository extends Repository<MenuCategory, UUID> {

    List<MenuCategory> findActive();
}
