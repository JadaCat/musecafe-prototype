package com.musecafe.inventory.controller;

import com.musecafe.common.Role;
import com.musecafe.common.ValidationException;
import com.musecafe.inventory.model.UnitOfMeasure;
import com.musecafe.inventory.service.InventoryService;
import com.musecafe.middleware.routing.BaseController;
import com.musecafe.middleware.routing.Request;
import com.musecafe.middleware.routing.Response;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.security.Session;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * FC-05 controller (UML D3). Guards: restock, recordWaste and lowStock need BARISTA or MANAGER; addItem, adjust,
 * defineRecipe, registerSupplier and assignSupplier need MANAGER. This is the only authorization layer for inventory
 * administration (inventory has no account dependency in D0).
 * <p>
 * handleDefineRecipe checks {@code menuItemExists} (wired by the composition root to MenuService) before calling the
 * service; limitation L3: internal callers of defineRecipe are not checked. Ingredient format:
 * {@code ingredients=<inventoryItemId>:<quantity>,...}.
 */
public class InventoryController extends BaseController {

    private InventoryService inventoryService;
    private final Predicate<UUID> menuItemExists;

    public InventoryController(InventoryService inventoryService, Predicate<UUID> menuItemExists,
                               AuthenticationManager authenticationManager, AuthorizationManager authorizationManager) {
        super(authenticationManager, authorizationManager);
        this.inventoryService = Objects.requireNonNull(inventoryService, "inventoryService");
        this.menuItemExists = Objects.requireNonNull(menuItemExists, "menuItemExists");
    }

    @Override
    public Response handle(Request request, String action) {
        try {
            switch (action) {
                case "addItem": return handleAddItem(request);
                case "restock": return handleRestock(request);
                case "recordWaste": return handleRecordWaste(request);
                case "adjust": return handleAdjust(request);
                case "defineRecipe": return handleDefineRecipe(request);
                case "lowStock": return handleLowStock(request);
                case "registerSupplier": return handleRegisterSupplier(request);
                case "assignSupplier": return handleAssignSupplier(request);
                default: return Response.error(404, "Unknown action: " + action);
            }
        } catch (RuntimeException e) {
            return handleException(e);
        }
    }

    private Response handleAddItem(Request request) {
        requireRoles(request, Role.MANAGER);
        UUID id = inventoryService.addInventoryItem(request.getParameter("name"), parseUnit(request.getParameter("unit")),
                parseDecimal(request.getParameter("initialQuantity")), parseDecimal(request.getParameter("reorderLevel")));
        return Response.created(id);
    }

    private Response handleRestock(Request request) {
        Session session = requireRoles(request, Role.BARISTA, Role.MANAGER);
        inventoryService.restock(request.getUuidParameter("itemId"), parseDecimal(request.getParameter("quantity")),
                request.getParameter("note"), session.getAccountId());
        return Response.ok(null);
    }

    private Response handleRecordWaste(Request request) {
        Session session = requireRoles(request, Role.BARISTA, Role.MANAGER);
        inventoryService.recordWaste(request.getUuidParameter("itemId"), parseDecimal(request.getParameter("quantity")),
                request.getParameter("reason"), session.getAccountId());
        return Response.ok(null);
    }

    private Response handleAdjust(Request request) {
        Session session = requireRoles(request, Role.MANAGER);
        inventoryService.adjustStock(request.getUuidParameter("itemId"),
                parseDecimal(request.getParameter("countedQuantity")), request.getParameter("reason"), session.getAccountId());
        return Response.ok(null);
    }

    private Response handleDefineRecipe(Request request) {
        requireRoles(request, Role.MANAGER);
        UUID menuItemId = request.getUuidParameter("menuItemId");
        if (!menuItemExists.test(menuItemId)) {
            return Response.error(404, "Menu item not found: " + menuItemId);
        }
        UUID id = inventoryService.defineRecipe(menuItemId, parseIngredients(request.getParameter("ingredients")));
        return Response.created(id);
    }

    private Response handleLowStock(Request request) {
        requireRoles(request, Role.BARISTA, Role.MANAGER);
        return Response.ok(inventoryService.getLowStockItems());
    }

    private Response handleRegisterSupplier(Request request) {
        requireRoles(request, Role.MANAGER);
        UUID id = inventoryService.registerSupplier(request.getParameter("name"), request.getParameter("contactEmail"),
                request.getParameter("phoneNumber"));
        return Response.created(id);
    }

    private Response handleAssignSupplier(Request request) {
        requireRoles(request, Role.MANAGER);
        inventoryService.assignItemToSupplier(request.getUuidParameter("supplierId"), request.getUuidParameter("itemId"));
        return Response.ok(null);
    }

    private Session requireRoles(Request request, Role... roles) {
        Session session = requireSession(request);
        requireAnyRole(session, roles);
        return session;
    }

    private static BigDecimal parseDecimal(String value) {
        try {
            return new BigDecimal(Objects.requireNonNull(value, "quantity"));
        } catch (NumberFormatException | NullPointerException e) {
            throw new ValidationException("Invalid quantity: " + value);
        }
    }

    private static UnitOfMeasure parseUnit(String value) {
        try {
            return UnitOfMeasure.valueOf(Objects.requireNonNull(value, "unit"));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new ValidationException("Invalid unit: " + value);
        }
    }

    private static Map<UUID, BigDecimal> parseIngredients(String value) {
        if (value == null || value.isBlank()) {
            throw new ValidationException("At least one ingredient is required");
        }
        Map<UUID, BigDecimal> ingredients = new LinkedHashMap<>();
        for (String pair : value.split(",")) {
            String[] parts = pair.trim().split(":");
            if (parts.length != 2) {
                throw new ValidationException("Invalid ingredient entry: " + pair);
            }
            try {
                if (ingredients.put(UUID.fromString(parts[0].trim()), parseDecimal(parts[1].trim())) != null) {
                    throw new ValidationException("Duplicate ingredient: " + parts[0]);
                }
            } catch (IllegalArgumentException e) {
                throw new ValidationException("Invalid inventory item ID: " + parts[0]);
            }
        }
        return ingredients;
    }
}
