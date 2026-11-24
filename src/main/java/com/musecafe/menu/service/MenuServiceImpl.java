package com.musecafe.menu.service;

import com.musecafe.common.Money;
import com.musecafe.common.NotFoundException;
import com.musecafe.common.ValidationException;
import com.musecafe.menu.model.MenuCategory;
import com.musecafe.menu.model.MenuItem;
import com.musecafe.menu.repository.MenuCategoryRepository;
import com.musecafe.menu.repository.MenuItemRepository;
import com.musecafe.middleware.audit.AuditAction;
import com.musecafe.middleware.audit.AuditEntry;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.middleware.transaction.Transaction;
import com.musecafe.middleware.transaction.TransactionManager;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * FC-02 service implementation (UML D3). Audits CREATE (category, item), UPDATE (move, price, availability)
 * and CANCEL (retire) with the supplied actor. Repository calls require IC1 implementations.
 * <p><b>PLACEHOLDER (IC1, PH-08, PH-11):</b> logic is implemented, but it runs only once repository implementations exist;
 * persistence and atomicity are not guaranteed in the structural phase (see docs/PLACEHOLDERS.md).
 */
public class MenuServiceImpl implements MenuService {

    private final MenuCategoryRepository categoryRepository;
    private final MenuItemRepository itemRepository;
    private final TransactionManager transactionManager;
    private final AuditLogger auditLogger;

    public MenuServiceImpl(MenuCategoryRepository categoryRepository, MenuItemRepository itemRepository,
                           TransactionManager transactionManager, AuditLogger auditLogger) {
        this.categoryRepository = Objects.requireNonNull(categoryRepository, "categoryRepository");
        this.itemRepository = Objects.requireNonNull(itemRepository, "itemRepository");
        this.transactionManager = Objects.requireNonNull(transactionManager, "transactionManager");
        this.auditLogger = Objects.requireNonNull(auditLogger, "auditLogger");
    }

    @Override
    public UUID createCategory(String name, String description, int displayOrder, UUID createdByAccountId) {
        return inTransaction(() -> {
            MenuCategory category = categoryRepository.save(new MenuCategory(name, description, displayOrder));
            auditLogger.record(new AuditEntry(createdByAccountId, AuditAction.CREATE, "MenuCategory", category.getId(),
                    "Category created: " + category.getName()));
            return category.getId();
        });
    }

    @Override
    public UUID addMenuItem(UUID categoryId, String name, String description, Money price, UUID createdByAccountId) {
        return inTransaction(() -> {
            requireActiveCategory(categoryId);
            MenuItem item = itemRepository.save(new MenuItem(categoryId, name, description, price));
            auditLogger.record(new AuditEntry(createdByAccountId, AuditAction.CREATE, "MenuItem", item.getId(),
                    "Item created: " + item.getName() + " at " + item.getPrice()));
            return item.getId();
        });
    }

    @Override
    public void moveMenuItem(UUID itemId, UUID targetCategoryId, UUID changedByAccountId) {
        inTransaction(() -> {
            requireActiveCategory(targetCategoryId);
            MenuItem item = findItem(itemId);
            UUID previous = item.getCategoryId();
            item.moveToCategory(targetCategoryId);
            itemRepository.save(item);
            auditLogger.record(new AuditEntry(changedByAccountId, AuditAction.UPDATE, "MenuItem", itemId,
                    "Category " + previous + " -> " + targetCategoryId));
            return null;
        });
    }

    @Override
    public void updatePrice(UUID itemId, Money newPrice, UUID changedByAccountId) {
        inTransaction(() -> {
            MenuItem item = findItem(itemId);
            Money previous = item.getPrice();
            item.changePrice(newPrice);
            itemRepository.save(item);
            auditLogger.record(new AuditEntry(changedByAccountId, AuditAction.UPDATE, "MenuItem", itemId,
                    "Price " + previous + " -> " + newPrice));
            return null;
        });
    }

    @Override
    public void setAvailability(UUID itemId, boolean available, UUID changedByAccountId) {
        inTransaction(() -> {
            MenuItem item = findItem(itemId);
            if (available) {
                item.markAvailable();
            } else {
                item.markUnavailable();
            }
            itemRepository.save(item);
            auditLogger.record(new AuditEntry(changedByAccountId, AuditAction.UPDATE, "MenuItem", itemId,
                    "Availability -> " + available));
            return null;
        });
    }

    @Override
    public void retireMenuItem(UUID itemId, UUID retiredByAccountId) {
        inTransaction(() -> {
            MenuItem item = findItem(itemId);
            item.retire();
            itemRepository.save(item);
            auditLogger.record(new AuditEntry(retiredByAccountId, AuditAction.CANCEL, "MenuItem", itemId, "Item retired"));
            return null;
        });
    }

    @Override
    public MenuItemSummary getMenuItemSummary(UUID itemId) {
        MenuItem item = findItem(itemId);
        String categoryName = categoryRepository.findById(item.getCategoryId()).map(MenuCategory::getName).orElse(null);
        return toSummary(item, categoryName);
    }

    @Override
    public boolean isOrderable(UUID itemId) {
        return itemRepository.findById(itemId).map(MenuItem::isOrderable).orElse(false);
    }

    @Override
    public List<MenuItemSummary> listOrderableItems() {
        return itemRepository.findOrderable().stream()
                .map(item -> toSummary(item,
                        categoryRepository.findById(item.getCategoryId()).map(MenuCategory::getName).orElse(null)))
                .collect(Collectors.toList());
    }

    private MenuItem findItem(UUID itemId) {
        return itemRepository.findById(itemId).orElseThrow(() -> new NotFoundException("MenuItem", itemId));
    }

    private MenuItemSummary toSummary(MenuItem item, String categoryName) {
        return new MenuItemSummary(item.getId(), item.getName(), item.getPrice(), categoryName, item.isOrderable());
    }

    private void requireActiveCategory(UUID categoryId) {
        MenuCategory category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new NotFoundException("MenuCategory", categoryId));
        if (!category.isActive()) {
            throw new ValidationException("Menu category is inactive: " + categoryId);
        }
    }

    /**
     * Runs the work as one transaction owned (or joined) by this service: commit on success, rollback and rethrow
     * otherwise. Errors are rolled back too: otherwise the transaction would stay bound to the thread and the next
     * call on it would join the stale transaction instead of committing on its own.
     */
    private <T> T inTransaction(Supplier<T> work) {
        Transaction transaction = transactionManager.begin();
        try {
            T result = work.get();
            transactionManager.commit(transaction);
            return result;
        } catch (RuntimeException | Error e) {
            try {
                transactionManager.rollback(transaction);
            } catch (RuntimeException rollbackFailure) {
                e.addSuppressed(rollbackFailure);              // R-J2-01: keep the original failure
            }
            throw e;
        }
    }
}
