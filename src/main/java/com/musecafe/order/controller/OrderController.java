package com.musecafe.order.controller;

import com.musecafe.account.controller.CustomerIdentity;
import com.musecafe.middleware.routing.BaseController;
import com.musecafe.middleware.routing.Request;
import com.musecafe.middleware.routing.Response;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.order.service.OrderService;
import java.util.Objects;
import java.util.UUID;

/**
 * Checkout and the customer's orders over HTTP (Milestone 2 P5). Every action needs a signed-in CUSTOMER
 * (401 / 403 otherwise); the customer id always comes from the session ({@link CustomerIdentity}), and another
 * customer's order is reported as 404. Read parameters: {@code idempotencyKey} (from the {@code Idempotency-Key}
 * header only), {@code cardToken}, and the {@code orderId} path variable.
 * <p>
 * Checkout answers 200 with the order whatever the payment outcome: the order exists either way, and its
 * {@code status} and {@code payment} say whether it was paid, declined ({@code canRetryPayment}) or is pending.
 */
public class OrderController extends BaseController {

    private final OrderService orderService;
    private final CustomerIdentity customerIdentity;

    public OrderController(OrderService orderService, CustomerIdentity customerIdentity,
                           AuthenticationManager authenticationManager, AuthorizationManager authorizationManager) {
        super(authenticationManager, authorizationManager);
        this.orderService = Objects.requireNonNull(orderService, "orderService");
        this.customerIdentity = Objects.requireNonNull(customerIdentity, "customerIdentity");
    }

    @Override
    public Response handle(Request request, String action) {
        try {
            UUID customerId = customerIdentity.requireCustomerId(requireSession(request));
            switch (action) {
                case "checkout":
                    return Response.ok(orderService.checkout(customerId, request.getParameter("idempotencyKey"),
                            request.getParameter("cardToken")));
                case "retryPayment":
                    return Response.ok(orderService.retryPayment(customerId, request.getUuidParameter("orderId"),
                            request.getParameter("cardToken")));
                case "getOrder":
                    return Response.ok(orderService.getOrder(customerId, request.getUuidParameter("orderId")));
                case "listOrders":
                    return Response.ok(orderService.listOrders(customerId));
                default:
                    return Response.error(404, "Unknown action: " + action);
            }
        } catch (RuntimeException e) {
            return handleException(e);
        }
    }
}
