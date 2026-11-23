package com.musecafe.inventory.repository;

import com.musecafe.inventory.model.Recipe;
import com.musecafe.middleware.data.Repository;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence contract for recipes (UML D3). Implementation: IC1. Database: unique menu_item_id.
 * <p><b>PLACEHOLDER (IC1, PH-08):</b> interface only; no implementation is shipped in the structural phase.
 */
public interface RecipeRepository extends Repository<Recipe, UUID> {

    Optional<Recipe> findByMenuItemId(UUID menuItemId);
}
