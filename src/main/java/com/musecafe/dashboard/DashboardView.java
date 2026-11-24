package com.musecafe.dashboard;

import com.musecafe.common.Money;
import com.musecafe.order.model.OrderStatus;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * The customer's dashboard (Milestone 2 P6): who they are, what is in their cart, and their latest orders.
 * Read-only; every value comes from the existing account, cart and order services.
 */
public record DashboardView(Account account, CartSummary cart, List<RecentOrder> recentOrders) {

    public DashboardView {
        recentOrders = List.copyOf(recentOrders);
    }

    /** @param name the customer's full name */
    public record Account(UUID customerId, String name, String email) {
    }

    /**
     * @param cartId            the open cart, or null if there is none
     * @param itemCount         units across all lines
     * @param subtotal          current-price subtotal of the lines that can be ordered now
     * @param allItemsOrderable true if every line can be ordered now (true for an empty cart)
     */
    public record CartSummary(UUID cartId, int itemCount, Money subtotal, boolean allItemsOrderable) {
    }

    /** @param receiptNumber the receipt of the successful payment, or null if the order is not paid */
    public record RecentOrder(UUID orderId, String orderNumber, OrderStatus status, Money total, LocalDateTime placedAt,
                              String receiptNumber) {
    }
}
