package com.musecafe.menu.controller;

import com.musecafe.common.Money;
import com.musecafe.common.Role;
import com.musecafe.common.ValidationException;
import com.musecafe.menu.service.MenuService;
import com.musecafe.middleware.routing.BaseController;
import com.musecafe.middleware.routing.Request;
import com.musecafe.middleware.routing.Response;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.security.Session;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * FC-02 controller (UML D3). listMenu is public; every administrative action requires MANAGER.
 * This controller is the only authorization layer for menu administration (menu has no account dependency in D0).
 */
public class MenuController extends BaseController {

    private MenuService menuService;

    public MenuController(MenuService menuService, AuthenticationManager authenticationManager,
                          AuthorizationManager authorizationManager) {
        super(authenticationManager, authorizationManager);
        this.menuService = Objects.requireNonNull(menuService, "menuService");
    }

    @Override
    public Response handle(Request request, String action) {
        try {
            switch (action) {
                case "listMenu": return handleListMenu(request);
                case "createCategory": return handleCreateCategory(request);
                case "addItem": return handleAddItem(request);
                case "moveItem": return handleMoveItem(request);
                case "updatePrice": return handleUpdatePrice(request);
                case "setAvailability": return handleSetAvailability(request);
                case "retireItem": return handleRetireItem(request);
                default: return Response.error(404, "Unknown action: " + action);
            }
        } catch (RuntimeException e) {
            return handleException(e);
        }
    }

    private Response handleListMenu(Request request) {
        return Response.ok(menuService.listOrderableItems());
    }

    private Response handleCreateCategory(Request request) {
        Session session = requireManager(request);
        UUID id = menuService.createCategory(request.getParameter("name"), request.getParameter("description"),
                parseInt(request.getParameter("displayOrder")), session.getAccountId());
        return Response.created(id);
    }

    private Response handleAddItem(Request request) {
        Session session = requireManager(request);
        UUID id = menuService.addMenuItem(request.getUuidParameter("categoryId"), request.getParameter("name"),
                request.getParameter("description"), parseMoney(request.getParameter("price")), session.getAccountId());
        return Response.created(id);
    }

    private Response handleMoveItem(Request request) {
        Session session = requireManager(request);
        menuService.moveMenuItem(request.getUuidParameter("itemId"), request.getUuidParameter("categoryId"),
                session.getAccountId());
        return Response.ok(null);
    }

    private Response handleUpdatePrice(Request request) {
        Session session = requireManager(request);
        menuService.updatePrice(request.getUuidParameter("itemId"), parseMoney(request.getParameter("price")),
                session.getAccountId());
        return Response.ok(null);
    }

    private Response handleSetAvailability(Request request) {
        Session session = requireManager(request);
        menuService.setAvailability(request.getUuidParameter("itemId"),
                Boolean.parseBoolean(request.getParameter("available")), session.getAccountId());
        return Response.ok(null);
    }

    private Response handleRetireItem(Request request) {
        Session session = requireManager(request);
        menuService.retireMenuItem(request.getUuidParameter("itemId"), session.getAccountId());
        return Response.ok(null);
    }

    private Session requireManager(Request request) {
        Session session = requireSession(request);
        requireAnyRole(session, Role.MANAGER);
        return session;
    }

    private static Money parseMoney(String value) {
        try {
            return Money.of(new BigDecimal(Objects.requireNonNull(value, "price")));
        } catch (NumberFormatException | NullPointerException e) {
            throw new ValidationException("Invalid amount: " + value);
        }
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(Objects.requireNonNull(value, "displayOrder"));
        } catch (NumberFormatException | NullPointerException e) {
            throw new ValidationException("Invalid number: " + value);
        }
    }
}
