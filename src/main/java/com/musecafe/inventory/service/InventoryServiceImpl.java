package com.musecafe.inventory.service;

import com.musecafe.common.MetricSummary;
import com.musecafe.common.NotFoundException;
import com.musecafe.common.ValidationException;
import com.musecafe.inventory.model.InventoryItem;
import com.musecafe.inventory.model.MovementType;
import com.musecafe.inventory.model.Recipe;
import com.musecafe.inventory.model.StockMovement;
import com.musecafe.inventory.model.Supplier;
import com.musecafe.inventory.model.UnitOfMeasure;
import com.musecafe.inventory.repository.InventoryItemRepository;
import com.musecafe.inventory.repository.RecipeRepository;
import com.musecafe.inventory.repository.SupplierRepository;
import com.musecafe.middleware.audit.AuditAction;
import com.musecafe.middleware.audit.AuditEntry;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.middleware.messaging.Message;
import com.musecafe.middleware.messaging.MessageService;
import com.musecafe.middleware.messaging.MessageType;
import com.musecafe.middleware.transaction.Transaction;
import com.musecafe.middleware.transaction.TransactionManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * FC-05 service implementation (UML D3).
 * <ul>
 *   <li>Every write runs in a transaction: top-level operations own it; {@link #deductForMenuItem} joins the
 *       order's transaction, so a failure on any line rolls back all lines and the order update together.</li>
 *   <li>Notifications (N1–N4): deductions never send; recordWaste and adjustStock send low-stock alerts to the
 *       configured manager address only after their own commit (best effort, at most once). Limitation L2:
 *       no push alert for low stock caused by orders.</li>
 *   <li>The all-or-nothing guarantee and the negative-stock and idempotency safeguards under concurrency rely on the
 *       transaction manager's physical rollback and the repository contract (PH-01 to PH-03, IC1).</li>
 * </ul>
 * <p><b>PLACEHOLDER (IC1, PH-08, PH-11, PH-12, PH-13):</b> logic is implemented, but it runs only once repository implementations exist;
 * persistence and atomicity are not guaranteed in the structural phase (see docs/PLACEHOLDERS.md).
 */
public class InventoryServiceImpl implements InventoryService {

    private final InventoryItemRepository itemRepository;
    private final RecipeRepository recipeRepository;
    private final SupplierRepository supplierRepository;
    private final TransactionManager transactionManager;
    private final AuditLogger auditLogger;
    private final MessageService messageService;
    private final String managerAlertEmail;

    public InventoryServiceImpl(InventoryItemRepository itemRepository, RecipeRepository recipeRepository,
                                SupplierRepository supplierRepository, TransactionManager transactionManager,
                                AuditLogger auditLogger, MessageService messageService, String managerAlertEmail) {
        this.itemRepository = Objects.requireNonNull(itemRepository, "itemRepository");
        this.recipeRepository = Objects.requireNonNull(recipeRepository, "recipeRepository");
        this.supplierRepository = Objects.requireNonNull(supplierRepository, "supplierRepository");
        this.transactionManager = Objects.requireNonNull(transactionManager, "transactionManager");
        this.auditLogger = Objects.requireNonNull(auditLogger, "auditLogger");
        this.messageService = Objects.requireNonNull(messageService, "messageService");
        this.managerAlertEmail = Objects.requireNonNull(managerAlertEmail, "managerAlertEmail");
    }

    @Override
    public UUID addInventoryItem(String name, UnitOfMeasure unit, BigDecimal initialQuantity, BigDecimal reorderLevel) {
        return inTransaction(() -> {
            InventoryItem item = itemRepository.save(new InventoryItem(name, unit, initialQuantity, reorderLevel));
            auditLogger.record(new AuditEntry(null, AuditAction.CREATE, "InventoryItem", item.getId(),
                    "Item created: " + item.getName()));
            return item.getId();
        });
    }

    @Override
    public void restock(UUID itemId, BigDecimal quantity, String note, UUID performedByAccountId) {
        inTransaction(() -> {
            InventoryItem item = findItem(itemId);
            item.restock(quantity, note, performedByAccountId);
            itemRepository.save(item);
            auditLogger.record(new AuditEntry(performedByAccountId, AuditAction.UPDATE, "InventoryItem", itemId,
                    "Restocked " + quantity));
            return null;
        });
    }

    @Override
    public void recordWaste(UUID itemId, BigDecimal quantity, String reason, UUID performedByAccountId) {
        InventoryItem saved = inTransaction(() -> {
            InventoryItem item = findItem(itemId);
            item.recordWaste(quantity, reason, performedByAccountId);
            InventoryItem result = itemRepository.save(item);
            auditLogger.record(new AuditEntry(performedByAccountId, AuditAction.UPDATE, "InventoryItem", itemId,
                    "Waste " + quantity + ": " + reason));
            return result;
        });
        if (saved.isBelowReorderLevel()) {
            notifyLowStock(saved);                                    // N2: after this operation's own commit
        }
    }

    @Override
    public void adjustStock(UUID itemId, BigDecimal countedQuantity, String reason, UUID performedByAccountId) {
        InventoryItem saved = inTransaction(() -> {
            InventoryItem item = itemRepository.findAllByIds(Set.of(itemId)).stream().findFirst()   // locks the row (S5)
                    .orElseThrow(() -> new NotFoundException("InventoryItem", itemId));
            item.adjustTo(countedQuantity, reason, performedByAccountId);
            InventoryItem result = itemRepository.save(item);
            auditLogger.record(new AuditEntry(performedByAccountId, AuditAction.UPDATE, "InventoryItem", itemId,
                    "Stock count adjusted to " + countedQuantity + ": " + reason));
            return result;
        });
        if (saved.isBelowReorderLevel()) {
            notifyLowStock(saved);
        }
    }

    @Override
    public UUID defineRecipe(UUID menuItemId, Map<UUID, BigDecimal> ingredientQuantities) {
        Objects.requireNonNull(menuItemId, "menuItemId");
        if (ingredientQuantities == null || ingredientQuantities.isEmpty()) {
            throw new ValidationException("A recipe needs at least one ingredient");
        }
        return inTransaction(() -> {
            List<InventoryItem> items = itemRepository.findAllByIds(ingredientQuantities.keySet());
            if (items.size() != ingredientQuantities.size()) {
                throw new ValidationException("Every recipe ingredient must be an existing inventory item");
            }
            Optional<Recipe> existing = recipeRepository.findByMenuItemId(menuItemId);
            Recipe recipe = existing.orElseGet(() -> new Recipe(menuItemId));
            recipe.replaceIngredients(ingredientQuantities);
            recipe = recipeRepository.save(recipe);
            auditLogger.record(new AuditEntry(null, existing.isPresent() ? AuditAction.UPDATE : AuditAction.CREATE,
                    "Recipe", recipe.getId(), "Recipe for menu item " + menuItemId));
            return recipe.getId();
        });
    }

    @Override
    public boolean hasSufficientStock(UUID menuItemId, int servings) {
        Optional<Recipe> recipe = recipeRepository.findByMenuItemId(menuItemId);
        if (recipe.isEmpty()) {
            return true;
        }
        Map<UUID, BigDecimal> requirements = recipe.get().calculateRequirements(servings);
        Map<UUID, InventoryItem> items = itemRepository.findAllByIds(requirements.keySet()).stream()
                .collect(Collectors.toMap(InventoryItem::getId, i -> i));
        return requirements.entrySet().stream()
                .allMatch(e -> items.containsKey(e.getKey()) && items.get(e.getKey()).hasAtLeast(e.getValue()));
    }

    @Override
    public void deductForMenuItem(UUID menuItemId, int servings, UUID orderItemId) {
        Objects.requireNonNull(orderItemId, "orderItemId");
        inTransaction(() -> {
            Optional<Recipe> recipe = recipeRepository.findByMenuItemId(menuItemId);
            if (recipe.isEmpty()) {
                return null;                                          // F1: nothing to deduct
            }
            Map<UUID, BigDecimal> requirements = recipe.get().calculateRequirements(servings);
            List<InventoryItem> items = itemRepository.findAllByIds(requirements.keySet()).stream()
                    .sorted(Comparator.comparing(InventoryItem::getId))     // S4: deterministic order
                    .collect(Collectors.toList());
            if (items.size() != requirements.size()) {
                throw new NotFoundException("InventoryItem", null);
            }
            for (InventoryItem item : items) {
                item.consume(requirements.get(item.getId()), orderItemId);
                itemRepository.save(item);
            }
            return null;
        });
    }

    @Override
    public List<StockLevelSummary> getLowStockItems() {
        return itemRepository.findBelowReorderLevel().stream()
                .map(i -> new StockLevelSummary(i.getId(), i.getName(), i.getUnit(), i.getQuantityOnHand(),
                        i.getReorderLevel(), i.isBelowReorderLevel()))
                .collect(Collectors.toList());
    }

    @Override
    public UUID registerSupplier(String name, String contactEmail, String phoneNumber) {
        return inTransaction(() -> {
            Supplier supplier = supplierRepository.save(new Supplier(name, contactEmail, phoneNumber));
            auditLogger.record(new AuditEntry(null, AuditAction.CREATE, "Supplier", supplier.getId(),
                    "Supplier registered: " + supplier.getName()));
            return supplier.getId();
        });
    }

    @Override
    public void assignItemToSupplier(UUID supplierId, UUID itemId) {
        inTransaction(() -> {
            if (!supplierRepository.existsById(supplierId)) {
                throw new NotFoundException("Supplier", supplierId);
            }
            InventoryItem item = findItem(itemId);
            item.assignSupplier(supplierId);
            itemRepository.save(item);
            auditLogger.record(new AuditEntry(null, AuditAction.UPDATE, "InventoryItem", itemId,
                    "Preferred supplier " + supplierId));
            return null;
        });
    }

    /**
     * Historical movement metrics per item (keys {@code received:<id>}, {@code consumed:<id>}, {@code wasted:<id>},
     * {@code adjustedNet:<id>}) and counts per type ({@code movementCount.<TYPE>}). Uses {@code findAll()} and
     * filters in memory (risk K4; proposal P1 not approved).
     */
    @Override
    public MetricSummary getStockSummary(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new ValidationException("Start date must not be after end date");
        }
        LocalDateTime start = from.atStartOfDay();
        LocalDateTime end = to.plusDays(1).atStartOfDay();
        Map<String, BigDecimal> metrics = new LinkedHashMap<>();
        for (MovementType type : MovementType.values()) {
            metrics.put("movementCount." + type, BigDecimal.ZERO);
        }
        for (InventoryItem item : itemRepository.findAll()) {
            for (StockMovement m : item.getMovements()) {
                if (m.getCreatedAt().isBefore(start) || !m.getCreatedAt().isBefore(end)) {
                    continue;
                }
                String key;
                switch (m.getType()) {
                    case RECEIPT: key = "received:"; break;
                    case CONSUMPTION: key = "consumed:"; break;
                    case WASTE: key = "wasted:"; break;
                    default: key = "adjustedNet:"; break;
                }
                metrics.merge(key + item.getId(), m.getQuantity(), BigDecimal::add);
                metrics.merge("movementCount." + m.getType(), BigDecimal.ONE, BigDecimal::add);
            }
        }
        return new MetricSummary("inventory", from, to, metrics);
    }

    private InventoryItem findItem(UUID itemId) {
        return itemRepository.findById(itemId).orElseThrow(() -> new NotFoundException("InventoryItem", itemId));
    }

    /** Best-effort low-stock alert to the configured manager address; never fails the caller. */
    private void notifyLowStock(InventoryItem item) {
        try {
            messageService.send(new Message(managerAlertEmail, MessageType.ALERT, "Low stock: " + item.getName(),
                    item.getName() + " is below its reorder level (on hand " + item.getQuantityOnHand() + " "
                            + item.getUnit() + ", reorder level " + item.getReorderLevel() + ")."));
        } catch (RuntimeException e) {
            Logger.getLogger(InventoryServiceImpl.class.getName()).warning("Low-stock alert not sent: " + e);
        }
    }

    private <T> T inTransaction(java.util.function.Supplier<T> work) {
        Transaction transaction = transactionManager.begin();
        try {
            T result = work.get();
            transactionManager.commit(transaction);
            return result;
        } catch (RuntimeException e) {
            try {
                transactionManager.rollback(transaction);
            } catch (RuntimeException rollbackFailure) {
                e.addSuppressed(rollbackFailure);              // R-J2-01: keep the original failure
            }
            throw e;
        }
    }
}
