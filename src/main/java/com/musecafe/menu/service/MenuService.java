package com.musecafe.menu.service;

import com.musecafe.common.Money;
import java.util.List;
import java.util.UUID;

/**
 * Public contract of FC-02 Menu Management (UML D3). Administrative operations take the acting account
 * and are audited; their MANAGER guard is enforced by {@code MenuController} (menu has no dependency on account).
 */
public interface MenuService {

    UUID createCategory(String name, String description, int displayOrder, UUID createdByAccountId);

    UUID addMenuItem(UUID categoryId, String name, String description, Money price, UUID createdByAccountId);

    void moveMenuItem(UUID itemId, UUID targetCategoryId, UUID changedByAccountId);

    void updatePrice(UUID itemId, Money newPrice, UUID changedByAccountId);

    void setAvailability(UUID itemId, boolean available, UUID changedByAccountId);

    void retireMenuItem(UUID itemId, UUID retiredByAccountId);

    MenuItemSummary getMenuItemSummary(UUID itemId);

    boolean isOrderable(UUID itemId);

    List<MenuItemSummary> listOrderableItems();
}
