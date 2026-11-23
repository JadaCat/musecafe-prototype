package com.musecafe.inventory.model;

import com.musecafe.common.BaseEntity;
import com.musecafe.common.ValidationException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Ingredient requirements for one menu item, referenced by ID only (UML D3; no dependency on the menu module).
 * Invariant: at most one {@link RecipeIngredient} per inventory item, so per-item idempotency is unambiguous.
 */
public class Recipe extends BaseEntity {

    private UUID menuItemId;
    private List<RecipeIngredient> ingredients;

    public Recipe(UUID menuItemId) {
        this.menuItemId = Objects.requireNonNull(menuItemId, "menuItemId");
        this.ingredients = new ArrayList<>();
    }

    /** @throws ValidationException if the inventory item is already an ingredient */
    public void addIngredient(UUID inventoryItemId, BigDecimal quantityPerServing) {
        Objects.requireNonNull(inventoryItemId, "inventoryItemId");
        if (ingredients.stream().anyMatch(i -> i.getInventoryItemId().equals(inventoryItemId))) {
            throw new ValidationException("Inventory item is already an ingredient: " + inventoryItemId);
        }
        ingredients.add(new RecipeIngredient(inventoryItemId, quantityPerServing));
        markUpdated();
    }

    /** @throws ValidationException if removing the last ingredient (a recipe needs at least one) */
    public void removeIngredient(UUID inventoryItemId) {
        boolean present = ingredients.stream().anyMatch(i -> i.getInventoryItemId().equals(inventoryItemId));
        if (present && ingredients.size() == 1) {
            throw new ValidationException("A recipe must keep at least one ingredient");
        }
        if (ingredients.removeIf(i -> i.getInventoryItemId().equals(inventoryItemId))) {
            markUpdated();
        }
    }

    /** Create-or-update support for defineRecipe (D3 F5). @throws ValidationException for an empty map */
    public void replaceIngredients(Map<UUID, BigDecimal> ingredientQuantities) {
        if (ingredientQuantities == null || ingredientQuantities.isEmpty()) {
            throw new ValidationException("A recipe needs at least one ingredient");
        }
        List<RecipeIngredient> replacement = new ArrayList<>();
        ingredientQuantities.forEach((itemId, quantity) -> replacement.add(new RecipeIngredient(itemId, quantity)));
        ingredients = replacement;
        markUpdated();
    }

    /** @return required quantity per inventory item for the given number of servings */
    public Map<UUID, BigDecimal> calculateRequirements(int servings) {
        Map<UUID, BigDecimal> requirements = new LinkedHashMap<>();
        for (RecipeIngredient ingredient : ingredients) {
            requirements.put(ingredient.getInventoryItemId(), ingredient.getRequiredQuantity(servings));
        }
        return requirements;
    }

    public List<RecipeIngredient> getIngredients() {
        return Collections.unmodifiableList(ingredients);
    }

    public UUID getMenuItemId() {
        return menuItemId;
    }
}
