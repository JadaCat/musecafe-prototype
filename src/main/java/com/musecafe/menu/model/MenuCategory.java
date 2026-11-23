package com.musecafe.menu.model;

import com.musecafe.common.BaseEntity;
import com.musecafe.common.ValidationException;

/**
 * Groups menu items for display (UML D3). Aggregation with {@code MenuItem} is implemented by
 * {@code MenuItem.categoryId}; the category holds no item list. Categories are deactivated, never deleted.
 */
public class MenuCategory extends BaseEntity {

    private String name;
    private String description;
    private int displayOrder;
    private boolean active;

    public MenuCategory(String name, String description, int displayOrder) {
        this.name = requireName(name);
        this.description = description;
        this.displayOrder = displayOrder;
        this.active = true;
    }

    public void rename(String newName) {
        this.name = requireName(newName);
        markUpdated();
    }

    public void changeDisplayOrder(int displayOrder) {
        this.displayOrder = displayOrder;
        markUpdated();
    }

    public void deactivate() {
        if (active) {
            active = false;
            markUpdated();
        }
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public int getDisplayOrder() {
        return displayOrder;
    }

    public boolean isActive() {
        return active;
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new ValidationException("Category name is required");
        }
        return name.trim();
    }
}
