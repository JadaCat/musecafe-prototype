package com.musecafe.cart.controller;

import com.musecafe.account.controller.CustomerIdentity;
import com.musecafe.cart.service.CartService;
import com.musecafe.common.ValidationException;
import com.musecafe.middleware.routing.BaseController;
import com.musecafe.middleware.routing.Request;
import com.musecafe.middleware.routing.Response;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.security.Session;
import java.util.Objects;
import java.util.UUID;

/**
 * The customer's cart over HTTP (Milestone 2 P3). Every action needs a signed-in CUSTOMER (401 / 403 otherwise).
 * <p>
 * <b>Identity.</b> The customer id is resolved from the session's account through {@link CustomerIdentity}; no
 * customer or cart id is ever read from the request, so a customer can only ever see and change their own cart.
 * Only {@code menuItemId} and {@code quantity} are read.
 */
public class CartController extends BaseController {

    private final CartService cartService;
    private final CustomerIdentity customerIdentity;

    public CartController(CartService cartService, CustomerIdentity customerIdentity,
                          AuthenticationManager authenticationManager, AuthorizationManager authorizationManager) {
        super(authenticationManager, authorizationManager);
        this.cartService = Objects.requireNonNull(cartService, "cartService");
        this.customerIdentity = Objects.requireNonNull(customerIdentity, "customerIdentity");
    }

    @Override
    public Response handle(Request request, String action) {
        try {
            switch (action) {
                case "view": return Response.ok(cartService.getCart(requireCustomer(request)));
                case "addItem": return handleAddItem(request);
                case "setQuantity": return handleSetQuantity(request);
                case "removeItem":
                    return Response.ok(cartService.removeItem(requireCustomer(request),
                            request.getUuidParameter("menuItemId")));
                case "clear": return Response.ok(cartService.clear(requireCustomer(request)));
                default: return Response.error(404, "Unknown action: " + action);
            }
        } catch (RuntimeException e) {
            return handleException(e);
        }
    }

    private Response handleAddItem(Request request) {
        UUID customerId = requireCustomer(request);
        String quantity = request.getParameter("quantity");
        return Response.ok(cartService.addItem(customerId, request.getUuidParameter("menuItemId"),
                quantity == null ? 1 : parseQuantity(quantity)));
    }

    private Response handleSetQuantity(Request request) {
        UUID customerId = requireCustomer(request);
        String quantity = request.getParameter("quantity");
        if (quantity == null) {
            throw new ValidationException("Missing parameter: quantity");
        }
        return Response.ok(cartService.setItemQuantity(customerId, request.getUuidParameter("menuItemId"),
                parseQuantity(quantity)));
    }

    /** 401 without a valid session, 403 for an account that is not a customer. */
    private UUID requireCustomer(Request request) {
        Session session = requireSession(request);
        return customerIdentity.requireCustomerId(session);
    }

    private static int parseQuantity(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new ValidationException("Quantity must be a whole number: " + value);
        }
    }
}
